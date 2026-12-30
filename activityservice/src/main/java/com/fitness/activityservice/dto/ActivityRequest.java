package com.fitness.activityservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fitness.activityservice.model.ActivityType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ActivityRequest {
    @Size(max = 128, message = "User ID must not exceed 128 characters")
    private String userId;

    @NotNull(message = "Activity type is required")
    private ActivityType type;

    @NotNull(message = "Duration is required")
    @Positive(message = "Duration must be positive")
    @Max(value = 1440, message = "Duration cannot exceed 1440 minutes")
    private Integer duration;

    @NotNull(message = "Calories burned is required")
    @PositiveOrZero(message = "Calories burned must be zero or positive")
    @Max(value = 50000, message = "Calories burned cannot exceed 50000")
    private Integer caloriesBurned;

    private LocalDateTime startTime;

    @Size(max = 50, message = "Additional metrics cannot exceed 50 entries")
    private Map<String, Object> additionalMetrics;
}
