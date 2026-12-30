package com.fitness.gateway;

import com.fitness.gateway.user.UserService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(GatewayRouteIntegrationTests.RouteTestJwtConfig.class)
class GatewayRouteIntegrationTests {

    private static final String ISSUER = "http://localhost:8181/realms/fitness-app";
    private static final String AUDIENCE = "oauth2-pkce-client";

    private static final AtomicReference<String> LAST_PATH = new AtomicReference<>();
    private static final AtomicReference<HttpHeaders> LAST_HEADERS = new AtomicReference<>();

    private static final DisposableServer DOWNSTREAM_SERVER = HttpServer.create()
            .host("127.0.0.1")
            .port(0)
            .handle((request, response) -> {
                String path = request.uri();
                LAST_PATH.set(path);
                HttpHeaders copied = new HttpHeaders();
                request.requestHeaders().forEach(entry -> copied.add(entry.getKey(), entry.getValue()));
                LAST_HEADERS.set(copied);

                if (path.startsWith("/api/activities")) {
                    return response.status(201)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .sendString(Mono.just("{\"service\":\"activity-service\",\"status\":\"PENDING\"}"));
                }
                if (path.startsWith("/api/users")) {
                    return response.status(200)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .sendString(Mono.just("{\"service\":\"user-service\",\"id\":\"u-1\"}"));
                }
                if (path.startsWith("/api/recommendations")) {
                    return response.status(200)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .sendString(Mono.just("{\"service\":\"ai-service\",\"recommendation\":\"Hydrate well\"}"));
                }
                return response.status(404).send();
            })
            .bindNow();

    @LocalServerPort
    private int gatewayPort;

    @MockitoBean
    private UserService userService;

    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void configureGatewayRoutes(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + DOWNSTREAM_SERVER.port();
        registry.add("spring.cloud.gateway.server.webflux.default-filters[0]", () -> "RemoveRequestHeader=X-User-ID");
        registry.add("spring.cloud.gateway.server.webflux.default-filters[1]",
                () -> "RemoveRequestHeader=" + UserService.INTERNAL_TOKEN_HEADER);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "user-service");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", () -> baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/api/users/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "activity-service");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].uri", () -> baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[1].predicates[0]", () -> "Path=/api/activities/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[2].id", () -> "ai-service");
        registry.add("spring.cloud.gateway.server.webflux.routes[2].uri", () -> baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[2].predicates[0]", () -> "Path=/api/recommendations/**");
    }

    @TestConfiguration
    static class RouteTestJwtConfig {
        static final KeyPair KEYS = generateRsaKeyPair();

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
        ReactiveJwtDecoder integrationJwtDecoder() {
            NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                    .withPublicKey((RSAPublicKey) KEYS.getPublic())
                    .build();
            decoder.setJwtValidator(JwtAudienceValidator.buildValidator(ISSUER, List.of(AUDIENCE), AUDIENCE));
            return decoder;
        }
    }

    @BeforeEach
    void setUpClient() {
        LAST_PATH.set(null);
        LAST_HEADERS.set(null);
        webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + gatewayPort)
                .build();
    }

    @AfterAll
    static void stopServer() {
        DOWNSTREAM_SERVER.disposeNow();
    }

    private String signToken(String sub) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(sub)
                .issuer(ISSUER)
                .audience(List.of(AUDIENCE))
                .claim("azp", AUDIENCE)
                .claim("email", sub + "@example.com")
                .issueTime(Date.from(Instant.now().minusSeconds(30)))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) RouteTestJwtConfig.KEYS.getPrivate()));
        return jwt.serialize();
    }

    @Test
    void activityRouteForwardsBearerJwtStripsSpoofedHeadersAndPropagatesCorrelationId() throws Exception {
        String token = signToken("user-sub-1");
        when(userService.validateUser("user-sub-1", token)).thenReturn(Mono.just(true));

        webTestClient.post()
                .uri("/api/activities")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-User-ID", "attacker-spoof")
                .header(UserService.INTERNAL_TOKEN_HEADER, "spoofed-internal")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"type\":\"RUNNING\",\"duration\":30,\"caloriesBurned\":250}")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.CREATED)
                .expectHeader().exists(KeycloakUserSyncFilter.CORRELATION_ID_HEADER)
                .expectBody()
                .jsonPath("$.service").isEqualTo("activity-service");

        assertEquals("/api/activities", LAST_PATH.get());
        HttpHeaders forwarded = LAST_HEADERS.get();
        assertNotNull(forwarded);
        assertEquals("Bearer " + token, forwarded.getFirst(HttpHeaders.AUTHORIZATION));
        assertFalse(forwarded.containsHeader("X-User-ID"));
        assertFalse(forwarded.containsHeader(UserService.INTERNAL_TOKEN_HEADER));
        assertTrue(forwarded.containsHeader(KeycloakUserSyncFilter.CORRELATION_ID_HEADER));
    }

    @Test
    void userAndAiRoutesForwardRequestsWhileValidateIsBlockedBeforeRouting() throws Exception {
        String token = signToken("user-sub-2");
        when(userService.validateUser("user-sub-2", token)).thenReturn(Mono.just(true));

        webTestClient.get()
                .uri("/api/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("user-service");
        assertEquals("/api/users/me", LAST_PATH.get());

        webTestClient.get()
                .uri("/api/recommendations/activity/act-1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("ai-service");
        assertEquals("/api/recommendations/activity/act-1", LAST_PATH.get());

        LAST_PATH.set(null);
        webTestClient.get()
                .uri("/api/users/user-sub-2/validate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isForbidden();
        assertNull(LAST_PATH.get());
    }

    @Test
    void unknownRouteStillRequiresAuthAndReturns404WhenAuthenticated() throws Exception {
        webTestClient.get()
                .uri("/api/unknown")
                .exchange()
                .expectStatus().isUnauthorized();

        String token = signToken("user-sub-3");
        when(userService.validateUser("user-sub-3", token)).thenReturn(Mono.just(true));

        webTestClient.get()
                .uri("/api/unknown")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isNotFound();
    }
}
