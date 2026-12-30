package com.fitness.gateway.user;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {

    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Service-Token";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);

    private final WebClient userServiceWebClient;

    @Value("${app.security.internal-token:}")
    private String internalToken;

    public Mono<Boolean> validateUser(String userId, String bearerToken) {
        log.debug("Validating user existence in user-service for subject {}", userId);
        return userServiceWebClient.get()
                .uri("/api/users/{userId}/validate", userId)
                .headers(headers -> applyAuthHeaders(headers, bearerToken))
                .retrieve()
                .bodyToMono(Boolean.class)
                .timeout(REQUEST_TIMEOUT)
                .onErrorResume(WebClientResponseException.class, e -> {
                    if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
                        return Mono.just(false);
                    }
                    log.warn("User validation failed with status {}", e.getStatusCode());
                    return Mono.error(new RuntimeException("User validation failed: " + e.getStatusCode()));
                });
    }

    public Mono<UserResponse> registerUser(RegisterRequest registerRequest, String bearerToken) {
        log.debug("Synchronizing user profile in user-service for subject {}", registerRequest.getKeycloakId());
        return userServiceWebClient.post()
                .uri("/api/users/register")
                .headers(headers -> applyAuthHeaders(headers, bearerToken))
                .bodyValue(registerRequest)
                .retrieve()
                .bodyToMono(UserResponse.class)
                .timeout(REQUEST_TIMEOUT)
                .onErrorResume(WebClientResponseException.class, e -> {
                    log.warn("User registration sync failed with status {}", e.getStatusCode());
                    return Mono.error(new RuntimeException("User registration failed: " + e.getStatusCode()));
                });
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
