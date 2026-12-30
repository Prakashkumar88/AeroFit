package com.fitness.aiservice;

import com.fitness.aiservice.event.ActivityCreatedEvent;
import com.fitness.aiservice.exception.InvalidActivityEventException;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.exception.TemporaryAiException;
import com.fitness.aiservice.models.ActivityType;
import com.fitness.aiservice.models.Recommendation;
import com.fitness.aiservice.models.RecommendationStatus;
import com.fitness.aiservice.repository.RecommendationRepository;
import com.fitness.aiservice.service.ActivityAIService;
import com.fitness.aiservice.service.ActivityMessageListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActivityMessageListenerTests {

    @Mock
    private ActivityAIService activityAIService;

    @Mock
    private RecommendationRepository recommendationRepository;

    @InjectMocks
    private ActivityMessageListener listener;

    private ActivityCreatedEvent validEvent(String eventId) {
        return ActivityCreatedEvent.builder()
                .eventId(eventId)
                .eventType(ActivityCreatedEvent.EVENT_TYPE_ACTIVITY_CREATED)
                .eventVersion(ActivityCreatedEvent.SUPPORTED_VERSION)
                .activityId("act-1")
                .userId("user-1")
                .activityType(ActivityType.RUNNING)
                .duration(35)
                .caloriesBurned(350)
                .occurredAt(Instant.now())
                .build();
    }

    @Test
    void processesValidEventTransitionsFromProcessingToCompleted() {
        ActivityCreatedEvent event = validEvent("evt-1");
        when(recommendationRepository.findByActivityId("act-1")).thenReturn(Optional.empty());
        when(recommendationRepository.save(any(Recommendation.class))).thenAnswer(inv -> inv.getArgument(0));
        when(activityAIService.populateRecommendation(any(), any())).thenAnswer(inv -> {
            Recommendation rec = inv.getArgument(1);
            rec.setStatus(RecommendationStatus.COMPLETED);
            rec.setRecommendation("Great pace");
            return rec;
        });

        listener.processActivity(event);

        ArgumentCaptor<Recommendation> savedCaptor = ArgumentCaptor.forClass(Recommendation.class);
        verify(recommendationRepository, times(2)).save(savedCaptor.capture());
        List<Recommendation> savedStates = savedCaptor.getAllValues();
        assertEquals(RecommendationStatus.COMPLETED, savedStates.get(1).getStatus());
        assertEquals("evt-1", savedStates.get(1).getLastEventId());
        assertEquals(1, savedStates.get(1).getAttemptCount());
    }

    @Test
    void duplicateDeliveryForCompletedActivityIsIdempotentlySkipped() {
        ActivityCreatedEvent duplicate = validEvent("evt-duplicate");
        Recommendation alreadyCompleted = Recommendation.builder()
                .id("rec-1")
                .activityId("act-1")
                .userId("user-1")
                .status(RecommendationStatus.COMPLETED)
                .recommendation("Existing coaching")
                .build();

        when(recommendationRepository.findByActivityId("act-1")).thenReturn(Optional.of(alreadyCompleted));

        listener.processActivity(duplicate);

        verify(activityAIService, never()).populateRecommendation(any(), any());
        verify(recommendationRepository, never()).save(any());
    }

    @Test
    void consumerRestartResumesInterruptedProcessingRecordAndIncrementsAttempts() {
        ActivityCreatedEvent redelivered = validEvent("evt-1");
        Recommendation interrupted = Recommendation.builder()
                .id("rec-1")
                .activityId("act-1")
                .userId("user-1")
                .status(RecommendationStatus.PROCESSING)
                .attemptCount(1)
                .build();

        when(recommendationRepository.findByActivityId("act-1")).thenReturn(Optional.of(interrupted));
        when(recommendationRepository.save(any(Recommendation.class))).thenAnswer(inv -> inv.getArgument(0));
        when(activityAIService.populateRecommendation(any(), any())).thenAnswer(inv -> {
            Recommendation rec = inv.getArgument(1);
            rec.setStatus(RecommendationStatus.COMPLETED);
            return rec;
        });

        listener.processActivity(redelivered);

        assertEquals(2, interrupted.getAttemptCount());
        assertEquals(RecommendationStatus.COMPLETED, interrupted.getStatus());
    }

    @Test
    void concurrentDuplicateInsertRecoversWhenWinnerAlreadyCompleted() {
        ActivityCreatedEvent event = validEvent("evt-race");
        Recommendation winner = Recommendation.builder()
                .id("rec-1")
                .activityId("act-1")
                .userId("user-1")
                .status(RecommendationStatus.COMPLETED)
                .build();

        when(recommendationRepository.findByActivityId("act-1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(recommendationRepository.save(any(Recommendation.class)))
                .thenThrow(new DuplicateKeyException("E11000 duplicate key"));

        listener.processActivity(event);

        verify(activityAIService, never()).populateRecommendation(any(), any());
    }

    @Test
    void invalidEventPersistsFailedStatusIfIdentifiableAndRethrowsForDlt() {
        ActivityCreatedEvent invalid = validEvent("evt-bad");
        invalid.setDuration(-5);

        doThrow(new InvalidActivityEventException("Activity duration must be positive"))
                .when(activityAIService).validateEvent(invalid);
        when(recommendationRepository.findByActivityId("act-1")).thenReturn(Optional.empty());

        assertThrows(InvalidActivityEventException.class, () -> listener.processActivity(invalid));

        ArgumentCaptor<Recommendation> captor = ArgumentCaptor.forClass(Recommendation.class);
        verify(recommendationRepository).save(captor.capture());
        assertEquals(RecommendationStatus.FAILED, captor.getValue().getStatus());
        verify(activityAIService, never()).populateRecommendation(any(), any());
    }

    @Test
    void temporaryFailureMarksPendingAndRethrowsAndPermanentFailureMarksFailed() {
        ActivityCreatedEvent event = validEvent("evt-1");
        when(recommendationRepository.findByActivityId("act-1")).thenReturn(Optional.empty());
        when(recommendationRepository.save(any(Recommendation.class))).thenAnswer(inv -> inv.getArgument(0));

        when(activityAIService.populateRecommendation(any(), any()))
                .thenThrow(new TemporaryAiException("Gemini 429 rate limit"));
        assertThrows(TemporaryAiException.class, () -> listener.processActivity(event));

        ArgumentCaptor<Recommendation> tempCaptor = ArgumentCaptor.forClass(Recommendation.class);
        verify(recommendationRepository, times(2)).save(tempCaptor.capture());
        assertEquals(RecommendationStatus.PENDING, tempCaptor.getAllValues().get(1).getStatus());

        Recommendation pending = tempCaptor.getAllValues().get(1);
        doReturn(Optional.of(pending)).when(recommendationRepository).findByActivityId("act-1");
        doThrow(new PermanentAiException("Invalid API key"))
                .when(activityAIService).populateRecommendation(any(), any());
        assertThrows(PermanentAiException.class, () -> listener.processActivity(event));
        assertEquals(RecommendationStatus.FAILED, pending.getStatus());
    }

    @Test
    void markFailedAfterRetriesExhaustedUpdatesPendingRecordWithoutOverwritingCompleted() {
        Recommendation pending = Recommendation.builder()
                .activityId("act-1")
                .userId("user-1")
                .status(RecommendationStatus.PENDING)
                .build();
        when(recommendationRepository.findByActivityId("act-1")).thenReturn(Optional.of(pending));

        listener.markFailedAfterRetriesExhausted(validEvent("evt-1"), "Retries exhausted");

        assertEquals(RecommendationStatus.FAILED, pending.getStatus());
        assertEquals("Retries exhausted", pending.getErrorReason());
        verify(recommendationRepository).save(pending);
    }

    @Test
    void databasePersistenceFailureDuringClaimOrSavePropagatesCleanly() {
        ActivityCreatedEvent event = validEvent("evt-db-fail");
        when(recommendationRepository.findByActivityId("act-1")).thenReturn(Optional.empty());
        when(recommendationRepository.save(any(Recommendation.class)))
                .thenThrow(new DataAccessResourceFailureException("MongoDB write timeout"));

        assertThrows(DataAccessResourceFailureException.class, () -> listener.processActivity(event));
        verify(activityAIService, never()).populateRecommendation(any(), any());
    }
}
