package com.fitness.aiservice.service;

import com.fitness.aiservice.dto.GeminiPromptRequest;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.exception.TemporaryAiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeoutException;

@Service
@Slf4j
public class GeminiService {

    private final WebClient webClient;

    @Value("${gemini.api.base-url:https://generativelanguage.googleapis.com/v1beta}")
    private String geminiBaseUrl;

    @Value("${gemini.api.model:gemini-3-flash-preview}")
    private String geminiModel;

    @Value("${gemini.api.url:}")
    private String geminiApiUrl;

    @Value("${gemini.api.key:}")
    private String geminiApiKey;

    @Value("${gemini.api.timeout-seconds:15}")
    private long timeoutSeconds;

    @Value("${gemini.api.temperature:0.4}")
    private double temperature;

    @Value("${gemini.api.max-output-tokens:1024}")
    private int maxOutputTokens;

    public GeminiService(WebClient.Builder webClientBuilder) {
        this.webClient = webClientBuilder.build();
    }

    public String getRecommendations(GeminiPromptRequest promptRequest) {
        if (promptRequest == null || !StringUtils.hasText(promptRequest.userPrompt())) {
            throw new PermanentAiException("Prompt request cannot be empty");
        }
        String endpointUrl = resolveEndpointUrl();
        if (!StringUtils.hasText(geminiApiKey)) {
            throw new PermanentAiException("Gemini API key is not configured");
        }

        Map<String, Object> requestBody = buildRequestBody(promptRequest);
        Duration timeout = Duration.ofSeconds(Math.max(1L, timeoutSeconds));

        try {
            String response = webClient.post()
                    .uri(endpointUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-goog-api-key", geminiApiKey)
                    .bodyValue(requestBody)
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(timeout)
                    .block();

            if (!StringUtils.hasText(response)) {
                throw new PermanentAiException("Gemini API returned an empty response");
            }
            return response;
        } catch (PermanentAiException ex) {
            throw ex;
        } catch (WebClientResponseException ex) {
            int status = ex.getStatusCode().value();
            if (status == 401 || status == 403) {
                log.error("Gemini API authentication/authorization failed with HTTP status {}", status);
                throw new PermanentAiException("Gemini API authentication failed (HTTP " + status + ")", ex);
            }
            if (status == 429) {
                if (isQuotaExhausted(ex.getResponseBodyAsString())) {
                    log.error("Gemini API quota exhausted (HTTP 429)");
                    throw new PermanentAiException("Gemini API quota exhausted (HTTP 429)", ex);
                }
                log.warn("Gemini API rate limited (HTTP 429)");
                throw new TemporaryAiException("Gemini API rate limit exceeded (HTTP 429)", ex);
            }
            if (ex.getStatusCode().is5xxServerError()) {
                log.warn("Gemini API unavailable with HTTP status {}", status);
                throw new TemporaryAiException("Gemini API temporarily unavailable (HTTP " + status + ")", ex);
            }
            log.error("Gemini API rejected request with HTTP status {}", status);
            throw new PermanentAiException("Gemini API rejected request (HTTP " + status + ")", ex);
        } catch (WebClientRequestException ex) {
            log.warn("Gemini API network error: {}", ex.getMessage());
            throw new TemporaryAiException("Gemini API network failure", ex);
        } catch (RuntimeException ex) {
            if (isTimeout(ex)) {
                log.warn("Gemini API request timed out after {}s", timeout.toSeconds());
                throw new TemporaryAiException("Gemini API request timed out", ex);
            }
            log.warn("Unexpected Gemini client failure: {}", ex.getMessage());
            throw new TemporaryAiException("Gemini API call failed", ex);
        }
    }

    String resolveEndpointUrl() {
        if (StringUtils.hasText(geminiApiUrl)) {
            return geminiApiUrl.trim();
        }
        if (!StringUtils.hasText(geminiBaseUrl) || !StringUtils.hasText(geminiModel)) {
            throw new PermanentAiException("Gemini API base URL or model is not configured");
        }
        String normalizedBase = geminiBaseUrl.trim();
        while (normalizedBase.endsWith("/")) {
            normalizedBase = normalizedBase.substring(0, normalizedBase.length() - 1);
        }
        return normalizedBase + "/models/" + geminiModel.trim() + ":generateContent";
    }

    private Map<String, Object> buildRequestBody(GeminiPromptRequest promptRequest) {
        Map<String, Object> body = new LinkedHashMap<>();

        if (StringUtils.hasText(promptRequest.systemInstruction())) {
            body.put("systemInstruction", Map.of(
                    "parts", List.of(Map.of("text", promptRequest.systemInstruction()))
            ));
        }

        body.put("contents", List.of(
                Map.of(
                        "role", "user",
                        "parts", List.of(Map.of("text", promptRequest.userPrompt()))
                )
        ));

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("temperature", Math.min(2.0, Math.max(0.0, temperature)));
        generationConfig.put("maxOutputTokens", Math.max(128, maxOutputTokens));
        if (promptRequest.responseSchema() != null && !promptRequest.responseSchema().isEmpty()) {
            generationConfig.put("responseSchema", promptRequest.responseSchema());
        }
        body.put("generationConfig", generationConfig);
        return body;
    }

    private boolean isQuotaExhausted(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return false;
        }
        String lower = responseBody.toLowerCase(Locale.ROOT);
        return lower.contains("exceeded your current quota")
                || lower.contains("billing")
                || lower.contains("quota exhausted")
                || lower.contains("limit: 0");
    }

    private boolean isTimeout(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof TimeoutException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
