package com.fitness.aiservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Validated structured coaching response contract expected from Gemini JSON output.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StructuredAiCoachingOutput(
        String summary,
        List<String> workoutObservations,
        List<ImprovementItem> suggestedImprovements,
        List<String> recoverySuggestions,
        NextWorkoutItem nextWorkoutSuggestion,
        List<String> safetyGuidelines,
        String safetyDisclaimer
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImprovementItem(String area, String recommendation) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NextWorkoutItem(String workout, String description) {
    }
}
