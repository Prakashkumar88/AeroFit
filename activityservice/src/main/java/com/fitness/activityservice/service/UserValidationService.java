package com.fitness.activityservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserValidationService {

    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Service-Token";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);

    private final WebClient userServiceWebClient;

    @Value("${app.security.internal-token:}")
    private String internalToken;

    public boolean validateUser(String userId, String bearerToken) {
        if (!StringUtils.hasText(userId)) {
            return false;
        }
        String canonicalUserId = userId.trim();
        log.debug("Validating user existence in user-service for subject {}", canonicalUserId);
        try {
            Boolean result = userServiceWebClient.get()
                    .uri("/api/users/{userId}/validate", canonicalUserId)
                    .headers(headers -> applyAuthHeaders(headers, bearerToken))
                    .retrieve()
                    .bodyToMono(Boolean.class)
                    .timeout(REQUEST_TIMEOUT)
                    .block();
            return Boolean.TRUE.equals(result);
        } catch (WebClientResponseException e) {
            if (e.getStatusCode().is5xxServerError()) {
                log.error("User validation service returned {} for subject {}", e.getStatusCode(), canonicalUserId);
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE, "User validation service is temporarily unavailable", e);
            }
            log.warn("User validation rejected with status {} for subject {}", e.getStatusCode(), canonicalUserId);
            return false;
        } catch (RuntimeException e) {
            log.error("User validation error for subject {}: {}", canonicalUserId, e.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "User validation service is temporarily unavailable", e);
        }
    }

    private void applyAuthHeaders(HttpHeaders headers, String bearerToken) {
        if (StringUtils.hasText(bearerToken)) {
            headers.setBearerAuth(bearerToken);
        }
        if (StringUtils.hasText(internalToken)) {
            headers.set(INTERNAL_TOKEN_HEADER, internalToken);
        }
    }
}
