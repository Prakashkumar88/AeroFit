package com.fitness.aiservice.service;

import com.fitness.aiservice.dto.GeminiPromptRequest;
import com.fitness.aiservice.dto.StructuredAiCoachingOutput;
import com.fitness.aiservice.event.ActivityCreatedEvent;
import com.fitness.aiservice.exception.InvalidActivityEventException;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.models.Recommendation;
import com.fitness.aiservice.models.RecommendationStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Slf4j
@RequiredArgsConstructor
public class ActivityAIService {

    static final String DEFAULT_SAFETY_DISCLAIMER =
            "General fitness guidance only, not medical advice. Consult a qualified healthcare professional before making major training changes or if you experience pain.";

    private static final String SYSTEM_INSTRUCTION = """
            You are a general fitness coaching assistant. Provide practical, encouraging, non-medical workout observations and suggestions based strictly on the provided activity metrics.
            Rules:
            - Do NOT invent measurements, distances, paces, heart rates, or metrics that were not provided.
            - Do NOT make medical diagnoses, prescribe treatments, or claim health cures.
            - Frame all advice as general fitness guidance with a clear non-medical disclaimer.
            """;

    private static final Set<String> BLOCKED_FINISH_REASONS = Set.of(
            "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII"
    );

    private static final Map<String, Object> RESPONSE_SCHEMA = buildResponseSchema();

    private final GeminiService geminiService;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public void validateEvent(ActivityCreatedEvent event) {
        if (event == null) {
            throw new InvalidActivityEventException("Activity event payload is null");
        }
        if (!ActivityCreatedEvent.EVENT_TYPE_ACTIVITY_CREATED.equals(event.getEventType())) {
            throw new InvalidActivityEventException("Unsupported eventType: " + event.getEventType());
        }
        if (event.getEventVersion() != ActivityCreatedEvent.SUPPORTED_VERSION) {
            throw new InvalidActivityEventException("Unsupported eventVersion: " + event.getEventVersion());
        }
        if (!StringUtils.hasText(event.getEventId())) {
            throw new InvalidActivityEventException("Activity event is missing eventId");
        }
        if (!StringUtils.hasText(event.getActivityId())) {
            throw new InvalidActivityEventException("Activity event is missing activityId");
        }
        if (!StringUtils.hasText(event.getUserId())) {
            throw new InvalidActivityEventException("Activity event is missing userId");
        }
        if (event.getActivityType() == null) {
            throw new InvalidActivityEventException("Activity event is missing activityType");
        }
        if (event.getDuration() == null || event.getDuration() <= 0) {
            throw new InvalidActivityEventException("Activity duration must be positive");
        }
        if (event.getCaloriesBurned() == null || event.getCaloriesBurned() < 0) {
            throw new InvalidActivityEventException("Activity caloriesBurned must be non-negative");
        }
    }

    public Recommendation populateRecommendation(ActivityCreatedEvent event, Recommendation target) {
        validateEvent(event);
        GeminiPromptRequest promptRequest = buildPromptRequest(event);
        String rawResponse = geminiService.getRecommendations(promptRequest);
        StructuredAiCoachingOutput output = parseAndValidateResponse(event, rawResponse);
        return applyToRecommendation(event, output, target);
    }

    GeminiPromptRequest buildPromptRequest(ActivityCreatedEvent event) {
        String metricsText = formatMetrics(event.getAdditionalMetrics());
        String userPrompt = String.format("""
                Analyze this logged workout using ONLY the supplied facts:
                - Activity Type: %s
                - Duration: %d minutes
                - Calories Burned: %d kcal
                - Additional Metrics: %s

                Provide structured general fitness coaching feedback in JSON matching the requested schema.
                """,
                event.getActivityType(),
                event.getDuration(),
                event.getCaloriesBurned(),
                metricsText
        );
        return new GeminiPromptRequest(SYSTEM_INSTRUCTION, userPrompt, RESPONSE_SCHEMA);
    }

    private StructuredAiCoachingOutput parseAndValidateResponse(ActivityCreatedEvent event, String aiResponse) {
        if (!StringUtils.hasText(aiResponse)) {
            throw new PermanentAiException("Gemini returned an empty response");
        }

        StructuredAiCoachingOutput parsed;
        try {
            JsonNode rootNode = jsonMapper.readTree(aiResponse);
            JsonNode candidates = rootNode.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                throw new PermanentAiException("Gemini response missing candidates array");
            }

            JsonNode firstCandidate = candidates.get(0);
            String finishReason = firstCandidate.path("finishReason").asString("");
            if (BLOCKED_FINISH_REASONS.contains(finishReason)) {
                throw new PermanentAiException("Gemini response blocked by content policy (" + finishReason + ")");
            }
            if ("MAX_TOKENS".equals(finishReason)) {
                throw new PermanentAiException("Gemini response truncated at maxOutputTokens (MAX_TOKENS)");
            }

            JsonNode parts = firstCandidate.path("content").path("parts");
            if (!parts.isArray() || parts.isEmpty()) {
                throw new PermanentAiException("Gemini response missing content parts");
            }

            String rawText = parts.get(0).path("text").asString("");
            String cleanedJson = stripMarkdownFences(rawText).replaceAll(",\\s*([}\\]])", "$1");
            if (!StringUtils.hasText(cleanedJson)) {
                throw new PermanentAiException("Gemini response text was empty");
            }

            parsed = jsonMapper.readValue(cleanedJson, StructuredAiCoachingOutput.class);
        } catch (PermanentAiException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Malformed Gemini JSON for activity {} event {}: {}",
                    event.getActivityId(), event.getEventId(), ex.getMessage());
            throw new PermanentAiException("Gemini response contained malformed JSON", ex);
        }

        return validateStructuredOutput(parsed);
    }

    private StructuredAiCoachingOutput validateStructuredOutput(StructuredAiCoachingOutput output) {
        if (output == null) {
            throw new PermanentAiException("Gemini output could not be parsed");
        }
        if (!StringUtils.hasText(output.summary())) {
            throw new PermanentAiException("Gemini output missing required field: summary");
        }
        List<String> observations = cleanStringList(output.workoutObservations());
        if (observations.isEmpty()) {
            throw new PermanentAiException("Gemini output missing required field: workoutObservations");
        }

        List<StructuredAiCoachingOutput.ImprovementItem> improvements = cleanImprovements(output.suggestedImprovements());
        if (improvements.isEmpty()) {
            throw new PermanentAiException("Gemini output missing required field: suggestedImprovements");
        }

        List<String> recovery = cleanStringList(output.recoverySuggestions());
        if (recovery.isEmpty()) {
            throw new PermanentAiException("Gemini output missing required field: recoverySuggestions");
        }

        StructuredAiCoachingOutput.NextWorkoutItem nextWorkout = output.nextWorkoutSuggestion();
        if (nextWorkout == null
                || !StringUtils.hasText(nextWorkout.workout())
                || !StringUtils.hasText(nextWorkout.description())) {
            throw new PermanentAiException("Gemini output missing required field: nextWorkoutSuggestion");
        }

        List<String> safety = cleanStringList(output.safetyGuidelines());
        if (safety.isEmpty()) {
            throw new PermanentAiException("Gemini output missing required field: safetyGuidelines");
        }

        String disclaimer = StringUtils.hasText(output.safetyDisclaimer())
                ? output.safetyDisclaimer().trim()
                : DEFAULT_SAFETY_DISCLAIMER;

        return new StructuredAiCoachingOutput(
                output.summary().trim(),
                observations,
                improvements,
                recovery,
                new StructuredAiCoachingOutput.NextWorkoutItem(
                        nextWorkout.workout().trim(),
                        nextWorkout.description().trim()),
                safety,
                disclaimer
        );
    }

    private Recommendation applyToRecommendation(
            ActivityCreatedEvent event,
            StructuredAiCoachingOutput output,
            Recommendation target) {
        StringBuilder narrative = new StringBuilder(output.summary()).append("\n\nObservations:\n");
        for (String obs : output.workoutObservations()) {
            narrative.append("- ").append(obs).append("\n");
        }

        List<String> formattedImprovements = output.suggestedImprovements().stream()
                .map(item -> item.area() + ": " + item.recommendation())
                .toList();

        List<String> formattedSuggestions = new ArrayList<>();
        formattedSuggestions.add(
                output.nextWorkoutSuggestion().workout() + ": " + output.nextWorkoutSuggestion().description());
        for (String recoveryItem : output.recoverySuggestions()) {
            formattedSuggestions.add("Recovery: " + recoveryItem);
        }

        List<String> formattedSafety = new ArrayList<>(output.safetyGuidelines());
        if (!formattedSafety.contains(output.safetyDisclaimer())) {
            formattedSafety.add(output.safetyDisclaimer());
        }

        target.setActivityId(event.getActivityId().trim());
        target.setUserId(event.getUserId().trim());
        target.setType(event.getActivityType().name());
        target.setLastEventId(event.getEventId().trim());
        target.setStatus(RecommendationStatus.COMPLETED);
        target.setErrorReason(null);

        target.setSummary(output.summary());
        target.setObservations(output.workoutObservations());
        target.setRecoverySuggestions(output.recoverySuggestions());
        target.setSafetyDisclaimer(output.safetyDisclaimer());

        target.setRecommendation(narrative.toString().trim());
        target.setImprovements(formattedImprovements);
        target.setSuggestions(formattedSuggestions);
        target.setSafety(formattedSafety);
        return target;
    }

    private List<String> cleanStringList(List<String> raw) {
        if (raw == null) {
            return Collections.emptyList();
        }
        return raw.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .toList();
    }

    private List<StructuredAiCoachingOutput.ImprovementItem> cleanImprovements(
            List<StructuredAiCoachingOutput.ImprovementItem> raw) {
        if (raw == null) {
            return Collections.emptyList();
        }
        return raw.stream()
                .filter(item -> item != null
                        && StringUtils.hasText(item.area())
                        && StringUtils.hasText(item.recommendation()))
                .map(item -> new StructuredAiCoachingOutput.ImprovementItem(
                        item.area().trim(),
                        item.recommendation().trim()))
                .toList();
    }

    private String formatMetrics(Map<String, Object> metrics) {
        if (metrics == null || metrics.isEmpty()) {
            return "None supplied (do not invent measurements)";
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        metrics.forEach((key, value) -> {
            if (StringUtils.hasText(key) && value != null) {
                safe.put(key.trim(), value);
            }
        });
        return safe.isEmpty() ? "None supplied (do not invent measurements)" : safe.toString();
    }

    private String stripMarkdownFences(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return trimmed
                .replaceAll("^```(?:json)?\\s*", "")
                .replaceAll("\\s*```$", "")
                .trim();
    }

    private static Map<String, Object> buildResponseSchema() {
        Map<String, Object> improvementItemSchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "area", Map.of("type", "STRING"),
                        "recommendation", Map.of("type", "STRING")
                ),
                "required", List.of("area", "recommendation")
        );

        Map<String, Object> nextWorkoutSchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "workout", Map.of("type", "STRING"),
                        "description", Map.of("type", "STRING")
                ),
                "required", List.of("workout", "description")
        );

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("summary", Map.of("type", "STRING"));
        properties.put("workoutObservations", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        properties.put("suggestedImprovements", Map.of("type", "ARRAY", "items", improvementItemSchema));
        properties.put("recoverySuggestions", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        properties.put("nextWorkoutSuggestion", nextWorkoutSchema);
        properties.put("safetyGuidelines", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        properties.put("safetyDisclaimer", Map.of("type", "STRING"));

        return Map.of(
                "type", "OBJECT",
                "properties", properties,
                "required", List.of(
                        "summary",
                        "workoutObservations",
                        "suggestedImprovements",
                        "recoverySuggestions",
                        "nextWorkoutSuggestion",
                        "safetyGuidelines",
                        "safetyDisclaimer"
                )
        );
    }
}
