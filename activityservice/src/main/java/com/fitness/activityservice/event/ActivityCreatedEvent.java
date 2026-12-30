package com.fitness.activityservice.event;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fitness.activityservice.model.Activity;
import com.fitness.activityservice.model.ActivityType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

/**
 * Versioned Kafka integration event emitted after an activity is persisted in Activity Service.
 * Intentionally decoupled from the MongoDB {@link Activity} entity.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActivityCreatedEvent {

    public static final String EVENT_TYPE_ACTIVITY_CREATED = "ACTIVITY_CREATED";
    public static final int CURRENT_VERSION = 1;

    private String eventId;
    private String eventType;
    private int eventVersion;
    private String activityId;
    private String userId;
    private ActivityType activityType;
    private Integer duration;
    private Integer caloriesBurned;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private LocalDateTime startTime;

    private Map<String, Object> additionalMetrics;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant occurredAt;

    public static ActivityCreatedEvent from(Activity activity) {
        return ActivityCreatedEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType(EVENT_TYPE_ACTIVITY_CREATED)
                .eventVersion(CURRENT_VERSION)
                .activityId(activity.getId())
                .userId(activity.getUserId())
                .activityType(activity.getType())
                .duration(activity.getDuration())
                .caloriesBurned(activity.getCaloriesBurned())
                .startTime(activity.getStartTime())
                .additionalMetrics(activity.getAdditionalMetrics() != null
                        ? activity.getAdditionalMetrics()
                        : Collections.emptyMap())
                .occurredAt(Instant.now())
                .build();
    }
}
