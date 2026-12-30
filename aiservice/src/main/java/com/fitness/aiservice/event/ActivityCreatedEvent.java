package com.fitness.aiservice.event;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fitness.aiservice.models.ActivityType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Consumer-side DTO matching Activity Service's ActivityCreatedEvent JSON contract.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ActivityCreatedEvent {

    public static final String EVENT_TYPE_ACTIVITY_CREATED = "ACTIVITY_CREATED";
    public static final int SUPPORTED_VERSION = 1;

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
}
