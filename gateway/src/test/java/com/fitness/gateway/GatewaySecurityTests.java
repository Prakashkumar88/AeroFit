package com.fitness.gateway;

import com.fitness.gateway.user.RegisterRequest;
import com.fitness.gateway.user.UserResponse;
import com.fitness.gateway.user.UserService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@WebFluxTest(controllers = GatewaySecurityTests.TestDownstreamController.class)
@Import({SecurityConfig.class, GatewaySecurityTests.TestSecurityBeans.class, GatewaySecurityTests.TestDownstreamController.class})
class GatewaySecurityTests {

    private static final String ISSUER = "http://localhost:8181/realms/fitness-app";
    private static final String AUDIENCE = "oauth2-pkce-client";

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private UserService userService;

    @RestController
    static class TestDownstreamController {
        @GetMapping("/api/activities/echo")
        Map<String, Object> echoHeaders(ServerHttpRequest request) {
            return Map.of(
                    "hasXUserId", request.getHeaders().containsHeader("X-User-ID"),
                    "hasInternalToken", request.getHeaders().containsHeader(UserService.INTERNAL_TOKEN_HEADER),
                    "hasAuthorization", request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION),
                    "correlationId", request.getHeaders().getFirst(KeycloakUserSyncFilter.CORRELATION_ID_HEADER)
            );
        }

        @GetMapping("/api/users/{userId}/validate")
        Mono<Boolean> validateStub() {
            return Mono.just(true);
        }
    }

    @TestConfiguration
    static class TestSecurityBeans {
        static final KeyPair PRIMARY_KEYS = generateRsaKeyPair();
        static final KeyPair UNTRUSTED_KEYS = generateRsaKeyPair();

        private static KeyPair generateRsaKeyPair() {
            try {
                KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
                gen.initialize(2048);
                return gen.generateKeyPair();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Bean
        @Primary
        ReactiveJwtDecoder testReactiveJwtDecoder() {
            NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                    .withPublicKey((RSAPublicKey) PRIMARY_KEYS.getPublic())
                    .build();
            decoder.setJwtValidator(JwtAudienceValidator.buildValidator(ISSUER, List.of(AUDIENCE), AUDIENCE));
            return decoder;
        }
    }

    private String signToken(
            RSAPrivateKey key,
            String subject,
            String issuer,
            List<String> audience,
            String azp,
            Instant expiresAt) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(issuer)
                .issueTime(Date.from(Instant.now().minusSeconds(30)))
                .expirationTime(Date.from(expiresAt))
                .claim("email", subject + "@example.com")
                .claim("given_name", "Test")
                .claim("family_name", "User");
        if (audience != null) {
            builder.audience(audience);
        }
        if (azp != null) {
            builder.claim("azp", azp);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), builder.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    @Test
    void missingTokenReturnsStructured401Json() {
        webTestClient.get()
                .uri("/api/activities/echo")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().exists(HttpHeaders.WWW_AUTHENTICATE)
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.error").isEqualTo("Unauthorized");
    }

    @Test
    void malformedTokenReturnsUnauthorized() {
        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401);
    }

    @Test
    void untrustedSignatureTokenReturnsUnauthorized() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.UNTRUSTED_KEYS.getPrivate(),
                "user-1", ISSUER, List.of(AUDIENCE), AUDIENCE, Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void expiredTokenReturnsUnauthorized() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.PRIMARY_KEYS.getPrivate(),
                "user-1", ISSUER, List.of(AUDIENCE), AUDIENCE, Instant.now().minusSeconds(120));

        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void wrongIssuerTokenReturnsUnauthorized() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.PRIMARY_KEYS.getPrivate(),
                "user-1", "https://evil.example.com/realms/other", List.of(AUDIENCE), AUDIENCE, Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void wrongAudienceTokenReturnsUnauthorized() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.PRIMARY_KEYS.getPrivate(),
                "user-1", ISSUER, List.of("other-client"), "other-client", Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void validTokenStripsForgedIdentityHeadersPropagatesCorrelationIdAndSyncsNewUser() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.PRIMARY_KEYS.getPrivate(),
                "user-real-sub", ISSUER, List.of(AUDIENCE), AUDIENCE, Instant.now().plusSeconds(300));

        when(userService.validateUser("user-real-sub", token)).thenReturn(Mono.just(false));
        UserResponse synced = new UserResponse();
        synced.setId("db-1");
        synced.setKeycloakId("user-real-sub");
        synced.setEmail("user-real-sub@example.com");
        when(userService.registerUser(any(RegisterRequest.class), eq(token))).thenReturn(Mono.just(synced));

        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-User-ID", "victim-sub-forged")
                .header(UserService.INTERNAL_TOKEN_HEADER, "forged-secret")
                .header(KeycloakUserSyncFilter.CORRELATION_ID_HEADER, "corr-abc-123")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(KeycloakUserSyncFilter.CORRELATION_ID_HEADER, "corr-abc-123")
                .expectBody()
                .jsonPath("$.hasXUserId").isEqualTo(false)
                .jsonPath("$.hasInternalToken").isEqualTo(false)
                .jsonPath("$.hasAuthorization").isEqualTo(true)
                .jsonPath("$.correlationId").isEqualTo("corr-abc-123");

        verify(userService).validateUser("user-real-sub", token);
        verify(userService, never()).validateUser(eq("victim-sub-forged"), any());
        verify(userService).registerUser(any(RegisterRequest.class), eq(token));
    }

    @Test
    void existingUserDoesNotTriggerDuplicateRegistration() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.PRIMARY_KEYS.getPrivate(),
                "user-existing", ISSUER, List.of(AUDIENCE), AUDIENCE, Instant.now().plusSeconds(300));

        when(userService.validateUser("user-existing", token)).thenReturn(Mono.just(true));

        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk();

        verify(userService).validateUser("user-existing", token);
        verify(userService, never()).registerUser(any(), any());
    }

    @Test
    void downstreamUserSyncFailureDoesNotBlockAuthenticatedForwarding() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.PRIMARY_KEYS.getPrivate(),
                "user-sync-outage", ISSUER, List.of(AUDIENCE), AUDIENCE, Instant.now().plusSeconds(300));

        when(userService.validateUser("user-sync-outage", token))
                .thenReturn(Mono.error(new RuntimeException("user-service unavailable")));

        webTestClient.get()
                .uri("/api/activities/echo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists(KeycloakUserSyncFilter.CORRELATION_ID_HEADER);
    }

    @Test
    void internalValidateEndpointIsDeniedWith403JsonThroughGateway() throws Exception {
        String token = signToken(
                (RSAPrivateKey) TestSecurityBeans.PRIMARY_KEYS.getPrivate(),
                "user-1", ISSUER, List.of(AUDIENCE), AUDIENCE, Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri("/api/users/user-1/validate")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401);

        webTestClient.get()
                .uri("/api/users/user-1/validate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.status").isEqualTo(403)
                .jsonPath("$.error").isEqualTo("Forbidden");

        verify(userService, never()).validateUser(any(), any());
    }

    @Test
    void corsAllowsConfiguredOriginAndRejectsDisallowedOrigin() {
        webTestClient.options()
                .uri("http://localhost:8080/api/activities/echo")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type, X-Correlation-ID")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173")
                .expectHeader().exists(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS);

        webTestClient.options()
                .uri("http://localhost:8080/api/activities/echo")
                .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden();
    }
}
