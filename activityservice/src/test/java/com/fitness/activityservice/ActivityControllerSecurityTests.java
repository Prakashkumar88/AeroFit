package com.fitness.activityservice;

import com.fitness.activityservice.config.JwtAudienceValidator;
import com.fitness.activityservice.config.SecurityConfig;
import com.fitness.activityservice.controller.ActivityController;
import com.fitness.activityservice.dto.ActivityRequest;
import com.fitness.activityservice.dto.ActivityResponse;
import com.fitness.activityservice.exception.GlobalExceptionHandler;
import com.fitness.activityservice.model.ActivityType;
import com.fitness.activityservice.service.ActivityService;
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
import org.springframework.http.MediaType;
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
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ActivityController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, ActivityControllerSecurityTests.TestJwtConfig.class})
class ActivityControllerSecurityTests {

    private static final String ISSUER = "http://localhost:8181/realms/fitness-app";
    private static final String AUDIENCE = "oauth2-pkce-client";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ActivityService activityService;

    @TestConfiguration
    static class TestJwtConfig {
        static final KeyPair PRIMARY_KEYS = generateRsaKeyPair();
        static final KeyPair OTHER_KEYS = generateRsaKeyPair();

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

    private String signToken(RSAPrivateKey key, String sub, String issuer, List<String> aud, Instant exp) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(sub)
                .issuer(issuer)
                .audience(aud)
                .issueTime(Date.from(Instant.now().minusSeconds(30)))
                .expirationTime(Date.from(exp))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    @Test
    void missingAndInvalidTokensReturn401() throws Exception {
        mockMvc.perform(get("/api/activities"))
                .andExpect(status().isUnauthorized());

        String expired = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().minusSeconds(60));
        mockMvc.perform(get("/api/activities").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isUnauthorized());

        String wrongIssuer = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", "https://wrong-issuer.example.com", List.of(AUDIENCE), Instant.now().plusSeconds(300));
        mockMvc.perform(get("/api/activities").header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongIssuer))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void forgedXUserIdHeaderIsIgnoredAndJwtSubjectIsUsed() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        ActivityResponse response = new ActivityResponse();
        response.setId("act-1");
        response.setUserId("user-a");
        response.setType(ActivityType.RUNNING);
        response.setDuration(30);
        response.setCaloriesBurned(300);
        response.setAiProcessingStatus(ActivityService.AI_STATUS_PENDING);

        when(activityService.trackActivity(any(ActivityRequest.class), eq("user-a"), eq(token)))
                .thenReturn(response);

        mockMvc.perform(post("/api/activities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-User-ID", "victim-user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"RUNNING\",\"duration\":30,\"caloriesBurned\":300}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("act-1"))
                .andExpect(jsonPath("$.userId").value("user-a"))
                .andExpect(jsonPath("$.aiProcessingStatus").value("PENDING"));

        verify(activityService).trackActivity(any(ActivityRequest.class), eq("user-a"), eq(token));
    }

    @Test
    void existingFrontendPayloadFormatWithIsoTimestampAndMetricsIsCompatible() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        ActivityResponse response = new ActivityResponse();
        response.setId("act-compat-1");
        response.setUserId("user-a");
        response.setType(ActivityType.RUNNING);
        response.setDuration(45);
        response.setCaloriesBurned(455);
        response.setStartTime(LocalDateTime.of(2026, 12, 29, 18, 50));
        response.setAdditionalMetrics(Map.of("distance", "5.2", "pace", "5:30"));
        response.setAiProcessingStatus(ActivityService.AI_STATUS_PENDING);

        when(activityService.trackActivity(any(ActivityRequest.class), eq("user-a"), eq(token)))
                .thenReturn(response);

        mockMvc.perform(post("/api/activities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"RUNNING\",\"duration\":45,\"caloriesBurned\":455,\"startTime\":\"2026-12-29T18:50:00Z\",\"additionalMetrics\":{\"distance\":\"5.2\",\"pace\":\"5:30\"}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("act-compat-1"))
                .andExpect(jsonPath("$.type").value("RUNNING"))
                .andExpect(jsonPath("$.duration").value(45))
                .andExpect(jsonPath("$.caloriesBurned").value(455))
                .andExpect(jsonPath("$.additionalMetrics.distance").value("5.2"))
                .andExpect(jsonPath("$.aiProcessingStatus").value("PENDING"));
    }

    @Test
    void getUserActivitiesReturnsOnlyAuthenticatedUsersList() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        ActivityResponse item = new ActivityResponse();
        item.setId("act-1");
        item.setUserId("user-a");
        item.setType(ActivityType.CYCLING);
        item.setDuration(40);
        item.setCaloriesBurned(350);
        item.setAiProcessingStatus(ActivityService.AI_STATUS_PENDING);

        when(activityService.getUserActivities("user-a")).thenReturn(List.of(item));

        mockMvc.perform(get("/api/activities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-User-ID", "victim-user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("act-1"))
                .andExpect(jsonPath("$[0].userId").value("user-a"))
                .andExpect(jsonPath("$[0].aiProcessingStatus").value("PENDING"));

        verify(activityService).getUserActivities("user-a");
    }

    @Test
    void accessingAnotherUsersActivityReturns403() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(activityService.getActivityById("act-victim", "user-a"))
                .thenThrow(new AccessDeniedException("Not authorized to access this activity"));

        mockMvc.perform(get("/api/activities/act-victim")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void missingActivityReturns404() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(activityService.getActivityById("missing-id", "user-a"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Activity not found with id: missing-id"));

        mockMvc.perform(get("/api/activities/missing-id")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void retryAiProcessingReturns202ForOwnerAnd403ForOtherUser() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        ActivityResponse pending = new ActivityResponse();
        pending.setId("act-a");
        pending.setUserId("user-a");
        pending.setAiProcessingStatus(ActivityService.AI_STATUS_PENDING);

        when(activityService.retryAiProcessing("act-a", "user-a")).thenReturn(pending);
        when(activityService.retryAiProcessing("act-b", "user-a"))
                .thenThrow(new AccessDeniedException("Not authorized to access this activity"));

        mockMvc.perform(post("/api/activities/act-a/retry-ai")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.aiProcessingStatus").value("PENDING"));

        mockMvc.perform(post("/api/activities/act-b/retry-ai")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidPayloadReturns400WithFieldErrors() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        mockMvc.perform(post("/api/activities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"RUNNING\",\"duration\":-10,\"caloriesBurned\":60000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.duration").exists())
                .andExpect(jsonPath("$.fieldErrors.caloriesBurned").exists());

        mockMvc.perform(post("/api/activities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void databaseFailureReturns503WithoutLeakingMongoDetails() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(activityService.getUserActivities("user-a"))
                .thenThrow(new DataAccessResourceFailureException("Timed out connecting to mongodb+srv://secret-cluster"));

        mockMvc.perform(get("/api/activities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value("Activity persistence store is temporarily unavailable"))
                .andExpect(content().string(not(containsString("secret-cluster"))));
    }
}
