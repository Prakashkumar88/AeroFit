package com.fitness.activityservice;

import com.fitness.activityservice.dto.ActivityRequest;
import com.fitness.activityservice.dto.ActivityResponse;
import com.fitness.activityservice.event.ActivityCreatedEvent;
import com.fitness.activityservice.model.Activity;
import com.fitness.activityservice.model.ActivityType;
import com.fitness.activityservice.repository.ActivityRepository;
import com.fitness.activityservice.service.ActivityService;
import com.fitness.activityservice.service.UserValidationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActivityServiceTests {

    @Mock
    private ActivityRepository activityRepository;

    @Mock
    private UserValidationService userValidationService;

    @Mock
    private KafkaTemplate<String, ActivityCreatedEvent> kafkaTemplate;

    @InjectMocks
    private ActivityService activityService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(activityService, "topicName", "activity-events");
    }

    @Test
    void trackActivityRejectsMismatchedBodyUserId() {
        ActivityRequest req = new ActivityRequest();
        req.setUserId("victim-user");
        req.setType(ActivityType.RUNNING);
        req.setDuration(30);
        req.setCaloriesBurned(250);

        assertThrows(AccessDeniedException.class,
                () -> activityService.trackActivity(req, "user-a", "jwt-token"));
        verify(activityRepository, never()).save(any());
        verify(kafkaTemplate, never()).send(any(), any(), any());
    }

    @Test
    void trackActivityRejectsFutureStartTimeBeyondTolerance() {
        ActivityRequest req = new ActivityRequest();
        req.setType(ActivityType.RUNNING);
        req.setDuration(30);
        req.setCaloriesBurned(250);
        req.setStartTime(LocalDateTime.now(ZoneOffset.UTC).plusDays(3));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> activityService.trackActivity(req, "user-a", "jwt-token"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(activityRepository, never()).save(any());
    }

    @Test
    void trackActivitySavesAndPublishesVersionedActivityCreatedEvent() {
        ActivityRequest req = new ActivityRequest();
        req.setType(ActivityType.RUNNING);
        req.setDuration(30);
        req.setCaloriesBurned(250);
        req.setAdditionalMetrics(Map.of(" distance ", "5.2", "   ", "ignored"));

        when(userValidationService.validateUser("user-a", "jwt-token")).thenReturn(true);
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> {
            Activity a = inv.getArgument(0);
            a.setId("act-1");
            return a;
        });
        when(kafkaTemplate.send(eq("activity-events"), eq("user-a"), any(ActivityCreatedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        ActivityResponse res = activityService.trackActivity(req, "user-a", "jwt-token");

        assertEquals("act-1", res.getId());
        assertEquals("user-a", res.getUserId());
        assertNotNull(res.getStartTime());
        assertEquals(Map.of("distance", "5.2"), res.getAdditionalMetrics());
        assertEquals(ActivityService.AI_STATUS_PENDING, res.getAiProcessingStatus());

        ArgumentCaptor<ActivityCreatedEvent> eventCaptor = ArgumentCaptor.forClass(ActivityCreatedEvent.class);
        verify(kafkaTemplate).send(eq("activity-events"), eq("user-a"), eventCaptor.capture());

        ActivityCreatedEvent published = eventCaptor.getValue();
        assertNotNull(published.getEventId());
        assertEquals(ActivityCreatedEvent.EVENT_TYPE_ACTIVITY_CREATED, published.getEventType());
        assertEquals(ActivityCreatedEvent.CURRENT_VERSION, published.getEventVersion());
        assertEquals("act-1", published.getActivityId());
        assertEquals("user-a", published.getUserId());
        assertEquals(ActivityType.RUNNING, published.getActivityType());
        assertEquals(30, published.getDuration());
        assertEquals(250, published.getCaloriesBurned());
        assertNotNull(published.getOccurredAt());

        try (JacksonJsonSerializer<ActivityCreatedEvent> serializer = new JacksonJsonSerializer<>()) {
            serializer.setAddTypeInfo(false);
            String json = new String(serializer.serialize("activity-events", published), StandardCharsets.UTF_8);
            assertTrue(json.contains("\"eventType\":\"ACTIVITY_CREATED\""));
            assertTrue(json.contains("\"eventVersion\":1"));
            assertTrue(json.contains("\"activityId\":\"act-1\""));
            assertFalse(json.contains("@class"));
        }
    }

    @Test
    void trackActivityUnregisteredUserThrows403WithoutSaving() {
        ActivityRequest req = new ActivityRequest();
        req.setType(ActivityType.WALKING);
        req.setDuration(20);
        req.setCaloriesBurned(100);

        when(userValidationService.validateUser("user-a", "jwt-token")).thenReturn(false);

        assertThrows(AccessDeniedException.class,
                () -> activityService.trackActivity(req, "user-a", "jwt-token"));
        verify(activityRepository, never()).save(any());
        verify(kafkaTemplate, never()).send(any(), any(), any());
    }

    @Test
    void databaseFailurePropagatesWithoutPublishingToKafka() {
        ActivityRequest req = new ActivityRequest();
        req.setType(ActivityType.CYCLING);
        req.setDuration(45);
        req.setCaloriesBurned(400);

        when(userValidationService.validateUser("user-a", "jwt-token")).thenReturn(true);
        when(activityRepository.save(any(Activity.class)))
                .thenThrow(new DataAccessResourceFailureException("MongoDB connection refused"));

        assertThrows(DataAccessResourceFailureException.class,
                () -> activityService.trackActivity(req, "user-a", "jwt-token"));
        verify(kafkaTemplate, never()).send(any(), any(), any());
    }

    @Test
    void kafkaSynchronousFailurePreservesSavedActivityAndMarksQueueFailed() {
        ActivityRequest req = new ActivityRequest();
        req.setType(ActivityType.HIIT);
        req.setDuration(25);
        req.setCaloriesBurned(320);

        when(userValidationService.validateUser("user-a", "jwt-token")).thenReturn(true);
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> {
            Activity a = inv.getArgument(0);
            a.setId("act-kafka-sync-fail");
            return a;
        });
        when(kafkaTemplate.send(eq("activity-events"), eq("user-a"), any(ActivityCreatedEvent.class)))
                .thenThrow(new KafkaException("Broker unavailable"));

        ActivityResponse res = activityService.trackActivity(req, "user-a", "jwt-token");

        assertEquals("act-kafka-sync-fail", res.getId());
        assertEquals(ActivityService.AI_STATUS_QUEUE_FAILED, res.getAiProcessingStatus());
        verify(activityRepository).save(any(Activity.class));
    }

    @Test
    void kafkaAsyncFailurePreservesSavedActivityWithPendingStatus() {
        ActivityRequest req = new ActivityRequest();
        req.setType(ActivityType.SWIMMING);
        req.setDuration(40);
        req.setCaloriesBurned(380);

        when(userValidationService.validateUser("user-a", "jwt-token")).thenReturn(true);
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> {
            Activity a = inv.getArgument(0);
            a.setId("act-kafka-async-fail");
            return a;
        });
        CompletableFuture<SendResult<String, ActivityCreatedEvent>> failedFuture = new CompletableFuture<>();
        failedFuture.completeExceptionally(new RuntimeException("Async send timeout"));
        when(kafkaTemplate.send(eq("activity-events"), eq("user-a"), any(ActivityCreatedEvent.class)))
                .thenReturn(failedFuture);

        ActivityResponse res = activityService.trackActivity(req, "user-a", "jwt-token");

        assertEquals("act-kafka-async-fail", res.getId());
        assertEquals(ActivityService.AI_STATUS_PENDING, res.getAiProcessingStatus());
    }

    @Test
    void retryAiProcessingEnforcesOwnershipAndEmitsFreshEventId() {
        Activity saved = Activity.builder()
                .id("act-1")
                .userId("user-a")
                .type(ActivityType.RUNNING)
                .duration(30)
                .caloriesBurned(300)
                .build();

        when(activityRepository.findById("act-1")).thenReturn(Optional.of(saved));
        when(kafkaTemplate.send(eq("activity-events"), eq("user-a"), any(ActivityCreatedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        assertThrows(AccessDeniedException.class, () -> activityService.retryAiProcessing("act-1", "user-b"));

        ActivityResponse first = activityService.retryAiProcessing("act-1", "user-a");
        ActivityResponse second = activityService.retryAiProcessing("act-1", "user-a");

        assertEquals(ActivityService.AI_STATUS_PENDING, first.getAiProcessingStatus());
        assertEquals(ActivityService.AI_STATUS_PENDING, second.getAiProcessingStatus());

        ArgumentCaptor<ActivityCreatedEvent> captor = ArgumentCaptor.forClass(ActivityCreatedEvent.class);
        verify(kafkaTemplate, times(2)).send(eq("activity-events"), eq("user-a"), captor.capture());
        assertNotEquals(captor.getAllValues().get(0).getEventId(), captor.getAllValues().get(1).getEventId());
    }

    @Test
    void getUserActivitiesQueriesSortedAndNormalizesNullMetrics() {
        Activity saved = Activity.builder()
                .id("act-1")
                .userId("user-a")
                .type(ActivityType.YOGA)
                .duration(30)
                .caloriesBurned(120)
                .additionalMetrics(null)
                .build();

        when(activityRepository.findByUserIdOrderByCreatedAtDesc("user-a")).thenReturn(List.of(saved));

        List<ActivityResponse> results = activityService.getUserActivities(" user-a ");

        assertEquals(1, results.size());
        assertEquals(Map.of(), results.getFirst().getAdditionalMetrics());
        assertEquals(ActivityService.AI_STATUS_PENDING, results.getFirst().getAiProcessingStatus());
    }

    @Test
    void getActivityByIdEnforcesOwnershipValidationAndNotFound() {
        Activity ownedByB = Activity.builder().id("act-b").userId("user-b").type(ActivityType.YOGA).build();
        when(activityRepository.findById("act-b")).thenReturn(Optional.of(ownedByB));

        assertThrows(AccessDeniedException.class, () -> activityService.getActivityById("act-b", "user-a"));
        ActivityResponse response = activityService.getActivityById("act-b", "user-b");
        assertEquals("act-b", response.getId());
        assertEquals(ActivityService.AI_STATUS_PENDING, response.getAiProcessingStatus());

        when(activityRepository.findById("missing")).thenReturn(Optional.empty());
        ResponseStatusException notFound = assertThrows(ResponseStatusException.class,
                () -> activityService.getActivityById("missing", "user-a"));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());

        ResponseStatusException blankId = assertThrows(ResponseStatusException.class,
                () -> activityService.getActivityById("  ", "user-a"));
        assertEquals(HttpStatus.BAD_REQUEST, blankId.getStatusCode());
    }

    @Test
    void activityDocumentDefinesExpectedMongoIndexesAndFieldMapping() throws NoSuchFieldException {
        CompoundIndexes indexes = Activity.class.getAnnotation(CompoundIndexes.class);
        assertNotNull(indexes);
        assertEquals(2, indexes.value().length);

        Field metricsField = Activity.class.getDeclaredField("additionalMetrics").getAnnotation(Field.class);
        assertNotNull(metricsField);
        assertEquals("metrics", metricsField.value());
        assertTrue(indexes.value()[0].def().contains("userId"));
    }
}
