package com.fitness.activityservice.service;

import com.fitness.activityservice.dto.ActivityRequest;
import com.fitness.activityservice.dto.ActivityResponse;
import com.fitness.activityservice.event.ActivityCreatedEvent;
import com.fitness.activityservice.model.Activity;
import com.fitness.activityservice.repository.ActivityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ActivityService {

    public static final String AI_STATUS_PENDING = "PENDING";
    public static final String AI_STATUS_QUEUE_FAILED = "QUEUE_FAILED";

    private final ActivityRepository activityRepository;
    private final UserValidationService userValidationService;
    private final KafkaTemplate<String, ActivityCreatedEvent> kafkaTemplate;

    @Value("${kafka.topic.name}")
    private String topicName;

    public ActivityResponse trackActivity(ActivityRequest request, String authenticatedUserId, String bearerToken) {
        if (!StringUtils.hasText(authenticatedUserId)) {
            throw new AccessDeniedException("Authenticated user identity is required");
        }
        String canonicalUserId = authenticatedUserId.trim();

        if (StringUtils.hasText(request.getUserId()) && !canonicalUserId.equals(request.getUserId().trim())) {
            throw new AccessDeniedException("Cannot track activity for another user");
        }

        LocalDateTime resolvedStartTime = validateAndResolveStartTime(request.getStartTime());
        Map<String, Object> safeMetrics = sanitizeMetrics(request.getAdditionalMetrics());

        boolean isValidUser = userValidationService.validateUser(canonicalUserId, bearerToken);
        if (!isValidUser) {
            throw new AccessDeniedException("User is not registered or failed validation: " + canonicalUserId);
        }

        Activity activity = Activity.builder()
                .userId(canonicalUserId)
                .type(request.getType())
                .duration(request.getDuration())
                .caloriesBurned(request.getCaloriesBurned())
                .startTime(resolvedStartTime)
                .additionalMetrics(safeMetrics)
                .build();

        Activity savedActivity = activityRepository.save(activity);
        boolean published = publishActivityEvent(savedActivity);

        return mapToResponse(savedActivity, published ? AI_STATUS_PENDING : AI_STATUS_QUEUE_FAILED);
    }

    /**
     * Re-emits an ActivityCreatedEvent for an existing activity owned by the authenticated user.
     * Supports safe recovery after transient Kafka broker outages because downstream consumption is idempotent.
     */
    public ActivityResponse retryAiProcessing(String activityId, String authenticatedUserId) {
        Activity activity = loadOwnedActivity(activityId, authenticatedUserId);
        boolean published = publishActivityEvent(activity);
        return mapToResponse(activity, published ? AI_STATUS_PENDING : AI_STATUS_QUEUE_FAILED);
    }

    public List<ActivityResponse> getUserActivities(String authenticatedUserId) {
        if (!StringUtils.hasText(authenticatedUserId)) {
            throw new AccessDeniedException("Authenticated user identity is required");
        }
        List<Activity> activityList = activityRepository.findByUserIdOrderByCreatedAtDesc(authenticatedUserId.trim());
        return activityList.stream()
                .map(activity -> mapToResponse(activity, AI_STATUS_PENDING))
                .collect(Collectors.toList());
    }

    public ActivityResponse getActivityById(String activityId, String authenticatedUserId) {
        Activity activity = loadOwnedActivity(activityId, authenticatedUserId);
        return mapToResponse(activity, AI_STATUS_PENDING);
    }

    private Activity loadOwnedActivity(String activityId, String authenticatedUserId) {
        if (!StringUtils.hasText(authenticatedUserId)) {
            throw new AccessDeniedException("Authenticated user identity is required");
        }
        if (!StringUtils.hasText(activityId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Activity ID is required");
        }
        String canonicalUserId = authenticatedUserId.trim();
        String lookupId = activityId.trim();

        Activity activity = activityRepository.findById(lookupId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Activity not found with id: " + lookupId));

        if (!canonicalUserId.equals(activity.getUserId())) {
            throw new AccessDeniedException("Not authorized to access this activity");
        }
        return activity;
    }

    private boolean publishActivityEvent(Activity savedActivity) {
        ActivityCreatedEvent event = ActivityCreatedEvent.from(savedActivity);
        try {
            CompletableFuture<SendResult<String, ActivityCreatedEvent>> future =
                    kafkaTemplate.send(topicName, event.getUserId(), event);
            if (future == null) {
                log.warn("KafkaTemplate returned null future for activity {} event {} on topic {}",
                        event.getActivityId(), event.getEventId(), topicName);
                return false;
            }
            future.whenComplete((result, ex) -> {
                if (ex != null) {
                    log.error("Failed to publish event {} for activity {} to topic {}: {}",
                            event.getEventId(), event.getActivityId(), topicName, ex.getMessage());
                } else {
                    log.debug("Published event {} for activity {} to topic {}",
                            event.getEventId(), event.getActivityId(), topicName);
                }
            });
            return true;
        } catch (Exception e) {
            log.error("Error queuing event {} for activity {} on topic {}: {}",
                    event.getEventId(), event.getActivityId(), topicName, e.getMessage());
            return false;
        }
    }

    private LocalDateTime validateAndResolveStartTime(LocalDateTime requestedStartTime) {
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        if (requestedStartTime == null) {
            return nowUtc;
        }
        if (requestedStartTime.isAfter(nowUtc.plusHours(24))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Activity startTime cannot be more than 24 hours in the future");
        }
        return requestedStartTime;
    }

    private Map<String, Object> sanitizeMetrics(Map<String, Object> rawMetrics) {
        if (rawMetrics == null || rawMetrics.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        rawMetrics.forEach((key, value) -> {
            if (StringUtils.hasText(key) && value != null) {
                sanitized.put(key.trim(), value);
            }
        });
        return sanitized;
    }

    private ActivityResponse mapToResponse(Activity activity, String aiProcessingStatus) {
        ActivityResponse response = new ActivityResponse();
        response.setId(activity.getId());
        response.setUserId(activity.getUserId());
        response.setType(activity.getType());
        response.setDuration(activity.getDuration());
        response.setCaloriesBurned(activity.getCaloriesBurned());
        response.setStartTime(activity.getStartTime());
        response.setAdditionalMetrics(
                activity.getAdditionalMetrics() != null ? activity.getAdditionalMetrics() : Collections.emptyMap());
        response.setAiProcessingStatus(aiProcessingStatus);
        response.setCreatedAt(activity.getCreatedAt());
        response.setUpdatedAt(activity.getUpdatedAt());
        return response;
    }
}
