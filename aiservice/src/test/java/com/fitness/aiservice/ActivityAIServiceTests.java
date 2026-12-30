package com.fitness.aiservice;

import com.fitness.aiservice.dto.GeminiPromptRequest;
import com.fitness.aiservice.event.ActivityCreatedEvent;
import com.fitness.aiservice.exception.InvalidActivityEventException;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.models.ActivityType;
import com.fitness.aiservice.models.Recommendation;
import com.fitness.aiservice.models.RecommendationStatus;
import com.fitness.aiservice.service.ActivityAIService;
import com.fitness.aiservice.service.GeminiService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActivityAIServiceTests {

    @Mock
    private GeminiService geminiService;

    @InjectMocks
    private ActivityAIService activityAIService;

    private ActivityCreatedEvent validEvent() {
        return ActivityCreatedEvent.builder()
                .eventId("evt-1")
                .eventType(ActivityCreatedEvent.EVENT_TYPE_ACTIVITY_CREATED)
                .eventVersion(ActivityCreatedEvent.SUPPORTED_VERSION)
                .activityId("act-1")
                .userId("user-1")
                .activityType(ActivityType.RUNNING)
                .duration(40)
                .caloriesBurned(420)
                .additionalMetrics(Map.of("distance", "6.5"))
                .occurredAt(Instant.now())
                .build();
    }

    @Test
    void rejectsInvalidEventVersionsTypesAndMetrics() {
        assertThrows(InvalidActivityEventException.class, () -> activityAIService.validateEvent(null));

        ActivityCreatedEvent badVersion = validEvent();
        badVersion.setEventVersion(99);
        assertThrows(InvalidActivityEventException.class, () -> activityAIService.validateEvent(badVersion));

        ActivityCreatedEvent badDuration = validEvent();
        badDuration.setDuration(0);
        assertThrows(InvalidActivityEventException.class, () -> activityAIService.validateEvent(badDuration));

        ActivityCreatedEvent missingUser = validEvent();
        missingUser.setUserId(" ");
        assertThrows(InvalidActivityEventException.class, () -> activityAIService.validateEvent(missingUser));
    }

    @Test
    void populatesCompletedRecommendationFromStructuredGeminiJsonAndEnforcesPromptGuards() {
        String structuredPayload = """
                {
                  "candidates": [
                    {
                      "finishReason": "STOP",
                      "content": {
                        "parts": [
                          {
                            "text": "```json\\n{\\n  \\"summary\\": \\"Consistent 40-minute aerobic run.\\",\\n  \\"workoutObservations\\": [\\"Duration and calorie burn indicate moderate steady effort.\\", \\"Distance logged at 6.5 km.\\"],\\n  \\"suggestedImprovements\\": [{\\"area\\": \\"Pacing\\", \\"recommendation\\": \\"Keep the first 10 minutes relaxed.\\"}],\\n  \\"recoverySuggestions\\": [\\"Rehydrate and stretch calves gently.\\"],\\n  \\"nextWorkoutSuggestion\\": {\\"workout\\": \\"Easy Recovery Jog\\", \\"description\\": \\"25 minutes at conversational effort\\"},\\n  \\"safetyGuidelines\\": [\\"Warm up dynamically for 5 minutes.\\"],\\n  \\"safetyDisclaimer\\": \\"General fitness guidance only, not medical advice.\\"\\n}\\n```"
                          }
                        ]
                      }
                    }
                  ]
                }
                """;
        when(geminiService.getRecommendations(any(GeminiPromptRequest.class))).thenReturn(structuredPayload);

        Recommendation target = Recommendation.builder()
                .activityId("act-1")
                .userId("user-1")
                .attemptCount(1)
                .build();

        Recommendation result = activityAIService.populateRecommendation(validEvent(), target);

        ArgumentCaptor<GeminiPromptRequest> promptCaptor = ArgumentCaptor.forClass(GeminiPromptRequest.class);
        org.mockito.Mockito.verify(geminiService).getRecommendations(promptCaptor.capture());
        GeminiPromptRequest sentPrompt = promptCaptor.getValue();
        assertTrue(sentPrompt.systemInstruction().contains("Do NOT invent measurements"));
        assertTrue(sentPrompt.systemInstruction().contains("Do NOT make medical diagnoses"));
        assertTrue(sentPrompt.userPrompt().contains("Duration: 40 minutes"));
        assertNotNull(sentPrompt.responseSchema());

        assertEquals(RecommendationStatus.COMPLETED, result.getStatus());
        assertNull(result.getErrorReason());
        assertEquals("Consistent 40-minute aerobic run.", result.getSummary());
        assertEquals(2, result.getObservations().size());
        assertEquals(1, result.getRecoverySuggestions().size());
        assertEquals("General fitness guidance only, not medical advice.", result.getSafetyDisclaimer());
        assertTrue(result.getRecommendation().contains("Consistent 40-minute aerobic run."));
        assertEquals("Pacing: Keep the first 10 minutes relaxed.", result.getImprovements().getFirst());
        assertTrue(result.getSuggestions().contains("Easy Recovery Jog: 25 minutes at conversational effort"));
        assertTrue(result.getSuggestions().contains("Recovery: Rehydrate and stretch calves gently."));
        assertTrue(result.getSafety().contains("General fitness guidance only, not medical advice."));
    }

    @Test
    void handlesMissingAdditionalMetricsWithoutInventingValues() {
        ActivityCreatedEvent eventWithoutMetrics = validEvent();
        eventWithoutMetrics.setAdditionalMetrics(null);
        when(geminiService.getRecommendations(any(GeminiPromptRequest.class)))
                .thenReturn("""
                        {"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"{\\"summary\\":\\"Steady effort\\",\\"workoutObservations\\":[\\"40 minutes logged\\"],\\"suggestedImprovements\\":[{\\"area\\":\\"Consistency\\",\\"recommendation\\":\\"Maintain 3 sessions/week\\"}],\\"recoverySuggestions\\":[\\"Hydrate after training\\"],\\"nextWorkoutSuggestion\\":{\\"workout\\":\\"Brisk Walk\\",\\"description\\":\\"30 minutes easy\\"},\\"safetyGuidelines\\":[\\"Warm up first\\"]}"}]}}]}
                        """);

        Recommendation result = activityAIService.populateRecommendation(eventWithoutMetrics, new Recommendation());

        ArgumentCaptor<GeminiPromptRequest> captor = ArgumentCaptor.forClass(GeminiPromptRequest.class);
        org.mockito.Mockito.verify(geminiService).getRecommendations(captor.capture());
        assertTrue(captor.getValue().userPrompt().contains("None supplied (do not invent measurements)"));
        assertFalse(captor.getValue().userPrompt().contains("null"));
        assertNotNull(result.getSafetyDisclaimer());
    }

    @Test
    void emptyInvalidJsonMissingFieldsOrPolicyBlockThrowsPermanentAiException() {
        when(geminiService.getRecommendations(any(GeminiPromptRequest.class))).thenReturn("");
        assertThrows(PermanentAiException.class,
                () -> activityAIService.populateRecommendation(validEvent(), new Recommendation()));

        when(geminiService.getRecommendations(any(GeminiPromptRequest.class))).thenReturn("{\"candidates\":[]}");
        assertThrows(PermanentAiException.class,
                () -> activityAIService.populateRecommendation(validEvent(), new Recommendation()));

        when(geminiService.getRecommendations(any(GeminiPromptRequest.class)))
                .thenReturn("{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}");
        assertThrows(PermanentAiException.class,
                () -> activityAIService.populateRecommendation(validEvent(), new Recommendation()));

        when(geminiService.getRecommendations(any(GeminiPromptRequest.class)))
                .thenReturn("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"not-json\"}]}}]}");
        assertThrows(PermanentAiException.class,
                () -> activityAIService.populateRecommendation(validEvent(), new Recommendation()));

        // Missing required fields (workoutObservations, recoverySuggestions, nextWorkoutSuggestion, safetyGuidelines)
        when(geminiService.getRecommendations(any(GeminiPromptRequest.class)))
                .thenReturn("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{\\\"summary\\\":\\\"Only summary\\\"}\"}]}}]}");
        PermanentAiException missingFieldEx = assertThrows(PermanentAiException.class,
                () -> activityAIService.populateRecommendation(validEvent(), new Recommendation()));
        assertTrue(missingFieldEx.getMessage().contains("missing required field"));

        when(geminiService.getRecommendations(any(GeminiPromptRequest.class)))
                .thenReturn("{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"{\\\"summary\\\":\\\"Truncated\"}]}}]}");
        PermanentAiException maxTokensEx = assertThrows(PermanentAiException.class,
                () -> activityAIService.populateRecommendation(validEvent(), new Recommendation()));
        assertTrue(maxTokensEx.getMessage().contains("MAX_TOKENS"));
    }
}
