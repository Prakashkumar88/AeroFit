package com.fitness.aiservice.dto;

import java.util.Map;

/**
 * Internal server-side request contract passed to {@link com.fitness.aiservice.service.GeminiService}.
 */
public record GeminiPromptRequest(
        String systemInstruction,
        String userPrompt,
        Map<String, Object> responseSchema
) {
}
