package com.fitness.aiservice;

import com.fitness.aiservice.config.JwtAudienceValidator;
import com.fitness.aiservice.config.SecurityConfig;
import com.fitness.aiservice.controller.RecommendationController;
import com.fitness.aiservice.exception.GlobalExceptionHandler;
import com.fitness.aiservice.models.Recommendation;
import com.fitness.aiservice.models.RecommendationStatus;
import com.fitness.aiservice.service.RecommendationService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RecommendationController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, RecommendationControllerSecurityTests.TestJwtConfig.class})
class RecommendationControllerSecurityTests {

    private static final String ISSUER = "http://localhost:8181/realms/fitness-app";
    private static final String AUDIENCE = "oauth2-pkce-client";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RecommendationService recommendationService;

    @TestConfiguration
    static class TestJwtConfig {
        static final KeyPair PRIMARY_KEYS = generateRsaKeyPair();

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
        JwtDecoder testJwtDecoder() {
            NimbusJwtDecoder decoder = NimbusJwtDecoder
                    .withPublicKey((RSAPublicKey) PRIMARY_KEYS.getPublic())
                    .build();
            decoder.setJwtValidator(JwtAudienceValidator.buildValidator(ISSUER, List.of(AUDIENCE), AUDIENCE));
            return decoder;
        }
    }

    private String signToken(String sub, String issuer, List<String> aud, Instant exp) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(sub)
                .issuer(issuer)
                .audience(aud)
                .issueTime(Date.from(Instant.now().minusSeconds(30)))
                .expirationTime(Date.from(exp))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate()));
        return jwt.serialize();
    }

    @Test
    void unauthenticatedAndInvalidTokensReturn401() throws Exception {
        mockMvc.perform(get("/api/recommendations/activity/act-1"))
                .andExpect(status().isUnauthorized());

        String expired = signToken("user-a", ISSUER, List.of(AUDIENCE), Instant.now().minusSeconds(60));
        mockMvc.perform(get("/api/recommendations/user/user-a").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isUnauthorized());

        String wrongIssuer = signToken("user-a", "https://evil.example.com", List.of(AUDIENCE), Instant.now().plusSeconds(300));
        mockMvc.perform(get("/api/recommendations/user/user-a").header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongIssuer))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void accessingAnotherUsersRecommendationsReturns403() throws Exception {
        String token = signToken("user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(recommendationService.getUserRecommendation("user-b", "user-a"))
                .thenThrow(new AccessDeniedException("Forbidden"));
        when(recommendationService.getActivityRecommendation("act-b", "user-a"))
                .thenThrow(new AccessDeniedException("Forbidden"));

        mockMvc.perform(get("/api/recommendations/user/user-b")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/recommendations/activity/act-b")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void missingRecommendationReturns404AndOwnerReceivesCompletedOrFailedStatus() throws Exception {
        String token = signToken("user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        Recommendation completed = Recommendation.builder()
                .id("rec-1")
                .activityId("act-a")
                .userId("user-a")
                .status(RecommendationStatus.COMPLETED)
                .recommendation("Solid pace!")
                .build();

        Recommendation failed = Recommendation.builder()
                .id("rec-2")
                .activityId("act-failed")
                .userId("user-a")
                .status(RecommendationStatus.FAILED)
                .errorReason("AI provider temporarily unavailable")
                .build();

        when(recommendationService.getActivityRecommendation("act-a", "user-a")).thenReturn(completed);
        when(recommendationService.getActivityRecommendation("act-failed", "user-a")).thenReturn(failed);
        when(recommendationService.getUserRecommendation("user-a", "user-a")).thenReturn(List.of(completed, failed));
        when(recommendationService.getActivityRecommendation("act-missing", "user-a"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"));

        mockMvc.perform(get("/api/recommendations/activity/act-a")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("rec-1"))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(get("/api/recommendations/activity/act-failed")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorReason").value("AI provider temporarily unavailable"));

        mockMvc.perform(get("/api/recommendations/user/user-a")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/recommendations/activity/act-missing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void databaseOutageReturns503WithoutLeakingMongoDetails() throws Exception {
        String token = signToken("user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(recommendationService.getUserRecommendation("user-a", "user-a"))
                .thenThrow(new DataAccessResourceFailureException("Failed connecting to mongodb+srv://secret-atlas"));

        mockMvc.perform(get("/api/recommendations/user/user-a")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(content().string(not(containsString("secret-atlas"))));
    }
}
