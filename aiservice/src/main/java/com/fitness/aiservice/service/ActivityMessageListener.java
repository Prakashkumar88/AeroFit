package com.fitness.aiservice.service;

import com.fitness.aiservice.event.ActivityCreatedEvent;
import com.fitness.aiservice.exception.InvalidActivityEventException;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.exception.TemporaryAiException;
import com.fitness.aiservice.models.Recommendation;
import com.fitness.aiservice.models.RecommendationStatus;
import com.fitness.aiservice.repository.RecommendationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Optional;

@Service
@Slf4j
@RequiredArgsConstructor
public class ActivityMessageListener {

    private static final int MAX_ERROR_REASON_LENGTH = 200;

    private final ActivityAIService activityAIService;
    private final RecommendationRepository recommendationRepository;

    @KafkaListener(
            topics = "${kafka.topic.name}",
            groupId = "${spring.kafka.consumer.group-id:activity-processor-group}"
    )
    public void processActivity(ActivityCreatedEvent event) {
        try {
            activityAIService.validateEvent(event);
        } catch (InvalidActivityEventException ex) {
            log.warn("Rejecting invalid activity event {}: {}",
                    event != null ? event.getEventId() : "null", ex.getMessage());
            markInvalidIfIdentifiable(event, ex.getMessage());
            throw ex;
        }

        String activityId = event.getActivityId().trim();
        String eventId = event.getEventId().trim();

        Recommendation current = claimForProcessing(event, activityId, eventId);
        if (current == null) {
            log.info("Idempotent skip for completed activity {} (event {})", activityId, eventId);
            return;
        }

        try {
            Recommendation completed = activityAIService.populateRecommendation(event, current);
            recommendationRepository.save(completed);
            log.info("Completed AI recommendation for activity {} (event {}, attempts={})",
                    activityId, eventId, completed.getAttemptCount());
        } catch (TemporaryAiException ex) {
            persistStatusSafely(current, RecommendationStatus.PENDING, sanitizeReason(ex.getMessage()));
            log.warn("Temporary AI failure for activity {} (event {}): {}", activityId, eventId, ex.getMessage());
            throw ex;
        } catch (PermanentAiException ex) {
            persistStatusSafely(current, RecommendationStatus.FAILED, sanitizeReason(ex.getMessage()));
            log.error("Permanent AI failure for activity {} (event {}): {}", activityId, eventId, ex.getMessage());
            throw ex;
        }
    }

    /**
     * Marks recommendation status FAILED once consumer retries are exhausted before routing to DLT.
     */
    public void markFailedAfterRetriesExhausted(ActivityCreatedEvent event, String reason) {
        if (event == null || !StringUtils.hasText(event.getActivityId())) {
            return;
        }
        String activityId = event.getActivityId().trim();
        try {
            Optional<Recommendation> existing = recommendationRepository.findByActivityId(activityId);
            if (existing.isPresent()) {
                Recommendation rec = existing.get();
                if (rec.getStatus() == RecommendationStatus.COMPLETED) {
                    return;
                }
                rec.setStatus(RecommendationStatus.FAILED);
                rec.setErrorReason(sanitizeReason(reason));
                recommendationRepository.save(rec);
            } else if (StringUtils.hasText(event.getUserId())) {
                Recommendation failed = Recommendation.builder()
                        .activityId(activityId)
                        .userId(event.getUserId().trim())
                        .type(event.getActivityType() != null ? event.getActivityType().name() : null)
                        .lastEventId(event.getEventId())
                        .attemptCount(1)
                        .status(RecommendationStatus.FAILED)
                        .errorReason(sanitizeReason(reason))
                        .build();
                recommendationRepository.save(failed);
            }
        } catch (DataAccessException ex) {
            log.error("Failed to persist terminal FAILED status for activity {}: {}", activityId, ex.getMessage());
        }
    }

    private Recommendation claimForProcessing(ActivityCreatedEvent event, String activityId, String eventId) {
        Optional<Recommendation> existingOpt = recommendationRepository.findByActivityId(activityId);
        if (existingOpt.isPresent()) {
            return updateExistingClaim(existingOpt.get(), eventId);
        }

        Recommendation fresh = Recommendation.builder()
                .activityId(activityId)
                .userId(event.getUserId().trim())
                .type(event.getActivityType().name())
                .status(RecommendationStatus.PROCESSING)
                .lastEventId(eventId)
                .attemptCount(1)
                .build();

        try {
            return recommendationRepository.save(fresh);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent consumer or redelivery inserted the unique activityId record first.
            Optional<Recommendation> raced = recommendationRepository.findByActivityId(activityId);
            if (raced.isPresent()) {
                return updateExistingClaim(raced.get(), eventId);
            }
            throw ex;
        }
    }

    private Recommendation updateExistingClaim(Recommendation existing, String eventId) {
        if (existing.getStatus() == RecommendationStatus.COMPLETED) {
            return null;
        }
        int nextAttempt = (existing.getAttemptCount() == null ? 0 : existing.getAttemptCount()) + 1;
        existing.setStatus(RecommendationStatus.PROCESSING);
        existing.setLastEventId(eventId);
        existing.setErrorReason(null);
        existing.setAttemptCount(nextAttempt);
        return recommendationRepository.save(existing);
    }

    private void markInvalidIfIdentifiable(ActivityCreatedEvent event, String reason) {
        if (event == null || !StringUtils.hasText(event.getActivityId()) || !StringUtils.hasText(event.getUserId())) {
            return;
        }
        try {
            Optional<Recommendation> existing = recommendationRepository.findByActivityId(event.getActivityId().trim());
            if (existing.isPresent()) {
                Recommendation rec = existing.get();
                if (rec.getStatus() == RecommendationStatus.COMPLETED) {
                    return;
                }
                rec.setStatus(RecommendationStatus.FAILED);
                rec.setErrorReason(sanitizeReason(reason));
                recommendationRepository.save(rec);
                return;
            }
            Recommendation invalid = Recommendation.builder()
                    .activityId(event.getActivityId().trim())
                    .userId(event.getUserId().trim())
                    .type(event.getActivityType() != null ? event.getActivityType().name() : null)
                    .lastEventId(event.getEventId())
                    .attemptCount(1)
                    .status(RecommendationStatus.FAILED)
                    .errorReason(sanitizeReason(reason))
                    .build();
            recommendationRepository.save(invalid);
        } catch (DataAccessException ex) {
            log.warn("Unable to persist FAILED status for invalid event {}: {}", event.getActivityId(), ex.getMessage());
        }
    }

    private void persistStatusSafely(Recommendation rec, RecommendationStatus status, String errorReason) {
        try {
            rec.setStatus(status);
            rec.setErrorReason(errorReason);
            recommendationRepository.save(rec);
        } catch (DataAccessException ex) {
            log.warn("Unable to persist {} status for activity {}: {}", status, rec.getActivityId(), ex.getMessage());
        }
    }

    private String sanitizeReason(String reason) {
        if (!StringUtils.hasText(reason)) {
            return "AI recommendation processing failed";
        }
        String singleLine = reason.replaceAll("[\\r\\n]+", " ").trim();
        return singleLine.length() > MAX_ERROR_REASON_LENGTH
                ? singleLine.substring(0, MAX_ERROR_REASON_LENGTH)
                : singleLine;
    }
}
