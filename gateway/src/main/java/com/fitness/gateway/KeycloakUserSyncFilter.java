package com.fitness.gateway;

import com.fitness.gateway.user.RegisterRequest;
import com.fitness.gateway.user.UserResponse;
import com.fitness.gateway.user.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Synchronizes authenticated Keycloak users with user-service using strictly verified JWT claims,
 * propagates a sanitized X-Correlation-ID, and strips untrusted client identity/internal headers.
 * Instantiated inside SecurityConfig (not as a Spring bean) so it executes once after authorization.
 */
@Slf4j
@RequiredArgsConstructor
public class KeycloakUserSyncFilter implements WebFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("^[a-zA-Z0-9._-]{1,64}$");

    private final UserService userService;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String correlationId = resolveCorrelationId(exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER));

        // Never trust client-supplied identity or internal service headers.
        ServerHttpRequest sanitizedRequest = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove("X-User-ID");
                    headers.remove(UserService.INTERNAL_TOKEN_HEADER);
                    headers.set(CORRELATION_ID_HEADER, correlationId);
                })
                .build();
        exchange.getResponse().getHeaders().set(CORRELATION_ID_HEADER, correlationId);
        ServerWebExchange sanitizedExchange = exchange.mutate().request(sanitizedRequest).build();

        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .flatMap(jwtAuth -> syncIfNeeded(jwtAuth.getToken()))
                .then(Mono.defer(() -> chain.filter(sanitizedExchange)));
    }

    private String resolveCorrelationId(String candidate) {
        if (StringUtils.hasText(candidate) && SAFE_CORRELATION_ID.matcher(candidate.trim()).matches()) {
            return candidate.trim();
        }
        return UUID.randomUUID().toString();
    }

    private Mono<Void> syncIfNeeded(Jwt jwt) {
        String keycloakId = jwt.getSubject();
        if (!StringUtils.hasText(keycloakId)) {
            return Mono.empty();
        }
        String tokenValue = jwt.getTokenValue();

        Mono<Boolean> validationMono = userService.validateUser(keycloakId, tokenValue);
        if (validationMono == null) {
            return Mono.empty();
        }

        return validationMono
                .flatMap(exists -> {
                    if (Boolean.TRUE.equals(exists)) {
                        return Mono.empty();
                    }
                    RegisterRequest syncRequest = buildSyncRequest(jwt, keycloakId);
                    if (!StringUtils.hasText(syncRequest.getEmail())) {
                        log.warn("Cannot auto-sync user {} because JWT lacks email claim", keycloakId);
                        return Mono.empty();
                    }
                    Mono<UserResponse> registerMono = userService.registerUser(syncRequest, tokenValue);
                    return registerMono == null ? Mono.empty() : registerMono.then();
                })
                .onErrorResume(ex -> {
                    log.warn("User sync skipped due to downstream error for subject {}: {}", keycloakId, ex.getMessage());
                    return Mono.empty();
                });
    }

    private RegisterRequest buildSyncRequest(Jwt jwt, String keycloakId) {
        RegisterRequest request = new RegisterRequest();
        request.setKeycloakId(keycloakId);
        request.setEmail(jwt.getClaimAsString("email"));
        request.setFirstName(jwt.getClaimAsString("given_name"));
        request.setLastName(jwt.getClaimAsString("family_name"));
        return request;
    }
}
