package com.fitness.aiservice;

import com.fitness.aiservice.dto.GeminiPromptRequest;
import com.fitness.aiservice.exception.PermanentAiException;
import com.fitness.aiservice.exception.TemporaryAiException;
import com.fitness.aiservice.service.GeminiService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiServiceTests {

    private GeminiService createService(ExchangeFunction fn, long timeoutSeconds) {
        WebClient.Builder builder = WebClient.builder().exchangeFunction(fn);
        GeminiService service = new GeminiService(builder);
        ReflectionTestUtils.setField(service, "geminiBaseUrl", "https://example.invalid/v1beta");
        ReflectionTestUtils.setField(service, "geminiModel", "gemini-3-flash-preview");
        ReflectionTestUtils.setField(service, "geminiApiUrl", "");
        ReflectionTestUtils.setField(service, "geminiApiKey", "super-secret-api-key");
        ReflectionTestUtils.setField(service, "timeoutSeconds", timeoutSeconds);
        ReflectionTestUtils.setField(service, "temperature", 0.4);
        ReflectionTestUtils.setField(service, "maxOutputTokens", 1024);
        return service;
    }

    private GeminiPromptRequest samplePrompt() {
        return new GeminiPromptRequest(
                "System coaching instructions",
                "User workout prompt",
                Map.of("type", "OBJECT")
        );
    }

    @Test
    void constructsModelUrlSendsServerSideKeyHeaderAndReturnsValidResponse() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        GeminiService service = createService(req -> {
            captured.set(req);
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"candidates\":[]}")
                    .build());
        }, 5);

        String response = service.getRecommendations(samplePrompt());

        assertEquals("{\"candidates\":[]}", response);
        assertEquals(
                URI.create("https://example.invalid/v1beta/models/gemini-3-flash-preview:generateContent"),
                captured.get().url());
        assertEquals("super-secret-api-key", captured.get().headers().getFirst("X-goog-api-key"));
        assertFalse(captured.get().url().toString().contains("super-secret-api-key"));
    }

    @Test
    void explicitUrlOverrideTakesPrecedenceWhenConfigured() {
        AtomicReference<URI> capturedUri = new AtomicReference<>();
        GeminiService service = createService(req -> {
            capturedUri.set(req.url());
            return Mono.just(ClientResponse.create(HttpStatus.OK).body("{\"ok\":true}").build());
        }, 5);
        ReflectionTestUtils.setField(service, "geminiApiUrl", "https://override.invalid/v1beta/models/custom:generateContent");

        service.getRecommendations(samplePrompt());

        assertEquals(URI.create("https://override.invalid/v1beta/models/custom:generateContent"), capturedUri.get());
    }

    @Test
    void emptyResponseThrowsPermanentAiException() {
        GeminiService blank = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.OK).body("   ").build()), 5);
        assertThrows(PermanentAiException.class, () -> blank.getRecommendations(samplePrompt()));

        GeminiService empty = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.OK).build()), 5);
        assertThrows(PermanentAiException.class, () -> empty.getRecommendations(samplePrompt()));
    }

    @Test
    void rateLimitThrowsTemporaryAiExceptionWhileQuotaExhaustionThrowsPermanentAiException() {
        GeminiService rateLimited = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.TOO_MANY_REQUESTS)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"error\":{\"message\":\"Rate limit reached, retry shortly\"}}")
                        .build()), 5);
        assertThrows(TemporaryAiException.class, () -> rateLimited.getRecommendations(samplePrompt()));

        GeminiService quotaExhausted = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.TOO_MANY_REQUESTS)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"error\":{\"message\":\"You exceeded your current quota, check billing details\"}}")
                        .build()), 5);
        assertThrows(PermanentAiException.class, () -> quotaExhausted.getRecommendations(samplePrompt()));
    }

    @Test
    void serverErrorsNetworkFailuresAndTimeoutsThrowTemporaryAiException() {
        GeminiService serverDown = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.SERVICE_UNAVAILABLE).build()), 5);
        assertThrows(TemporaryAiException.class, () -> serverDown.getRecommendations(samplePrompt()));

        GeminiService badGateway = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.BAD_GATEWAY).build()), 5);
        assertThrows(TemporaryAiException.class, () -> badGateway.getRecommendations(samplePrompt()));

        GeminiService slow = createService(
                req -> Mono.delay(Duration.ofSeconds(3)).then(Mono.just(ClientResponse.create(HttpStatus.OK).build())),
                1);
        assertThrows(TemporaryAiException.class, () -> slow.getRecommendations(samplePrompt()));

        GeminiService directTimeout = createService(
                req -> Mono.error(new TimeoutException("timed out")), 5);
        assertThrows(TemporaryAiException.class, () -> directTimeout.getRecommendations(samplePrompt()));

        GeminiService networkError = createService(
                req -> Mono.error(new WebClientRequestException(
                        new ConnectException("Connection refused"),
                        org.springframework.http.HttpMethod.POST,
                        URI.create("https://example.invalid/gemini"),
                        HttpHeaders.EMPTY)),
                5);
        assertThrows(TemporaryAiException.class, () -> networkError.getRecommendations(samplePrompt()));
    }

    @Test
    void invalidCredentialsBadRequestAndMissingConfigThrowPermanentAiExceptionWithoutLeakingKey() {
        GeminiService unauthorized = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.UNAUTHORIZED).build()), 5);
        PermanentAiException authEx = assertThrows(PermanentAiException.class,
                () -> unauthorized.getRecommendations(samplePrompt()));
        assertFalse(authEx.getMessage().contains("super-secret-api-key"));
        assertTrue(authEx.getMessage().contains("401"));

        GeminiService forbidden = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.FORBIDDEN).build()), 5);
        assertThrows(PermanentAiException.class, () -> forbidden.getRecommendations(samplePrompt()));

        GeminiService badRequest = createService(
                req -> Mono.just(ClientResponse.create(HttpStatus.BAD_REQUEST).build()), 5);
        assertThrows(PermanentAiException.class, () -> badRequest.getRecommendations(samplePrompt()));

        GeminiService unconfigured = new GeminiService(WebClient.builder());
        ReflectionTestUtils.setField(unconfigured, "geminiBaseUrl", "");
        ReflectionTestUtils.setField(unconfigured, "geminiModel", "");
        ReflectionTestUtils.setField(unconfigured, "geminiApiUrl", "");
        ReflectionTestUtils.setField(unconfigured, "geminiApiKey", "");
        assertThrows(PermanentAiException.class, () -> unconfigured.getRecommendations(samplePrompt()));
    }
}
