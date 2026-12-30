package com.fitness.userservice;

import com.fitness.userservice.config.JwtAudienceValidator;
import com.fitness.userservice.config.SecurityConfig;
import com.fitness.userservice.controller.UserController;
import com.fitness.userservice.dto.RegisterRequest;
import com.fitness.userservice.dto.UserResponse;
import com.fitness.userservice.exception.GlobalExceptionHandler;
import com.fitness.userservice.models.UserRole;
import com.fitness.userservice.services.UserService;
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

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = UserController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, UserControllerSecurityTests.TestJwtConfig.class})
class UserControllerSecurityTests {

    private static final String ISSUER = "http://localhost:8181/realms/fitness-app";
    private static final String AUDIENCE = "oauth2-pkce-client";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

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
                .claim("email", sub + "@example.com")
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/users/user-a"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user-a@example.com\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidAndExpiredTokensReturn401() throws Exception {
        String expired = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().minusSeconds(60));
        String wrongIssuer = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", "https://evil.example.com", List.of(AUDIENCE), Instant.now().plusSeconds(300));
        String wrongKey = signToken((RSAPrivateKey) TestJwtConfig.OTHER_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        mockMvc.perform(get("/api/users/user-a").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users/user-a").header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongIssuer))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users/user-a").header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongKey))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registerAndProfileNeverReturnPasswordInJson() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        UserResponse response = new UserResponse();
        response.setId("db-uuid-1");
        response.setKeycloakId("user-a");
        response.setEmail("user-a@example.com");
        response.setFirstName("Alice");
        response.setLastName("Smith");
        response.setRole(UserRole.USER);
        response.setCreatedAt(LocalDateTime.now());

        when(userService.register(any(RegisterRequest.class), eq("user-a"), eq("user-a@example.com")))
                .thenReturn(response);
        when(userService.getUserProfile("user-a", "user-a")).thenReturn(response);

        mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user-a@example.com\",\"keycloakId\":\"user-a\",\"firstName\":\"Alice\",\"password\":\"ignored-secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keycloakId").value("user-a"))
                .andExpect(jsonPath("$.email").value("user-a@example.com"))
                .andExpect(jsonPath("$.password").doesNotExist());

        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keycloakId").value("user-a"))
                .andExpect(jsonPath("$.password").doesNotExist());

        mockMvc.perform(get("/api/users/user-a")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void invalidRegisterPayloadReturns400WithFieldErrors() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.email").exists());

        mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.email").exists());

        mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{malformed-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void missingUserProfileReturns404() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(userService.getUserProfile("missing-user", "user-a"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        mockMvc.perform(get("/api/users/missing-user")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("User not found"));
    }

    @Test
    void databaseFailureReturns503WithoutLeakingConnectionDetails() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(userService.getUserProfile("user-a", "user-a"))
                .thenThrow(new DataAccessResourceFailureException("FATAL: password authentication failed for jdbc:postgresql://secret-db"));

        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value("User persistence store is temporarily unavailable"))
                .andExpect(content().string(not(containsString("secret-db"))));
    }

    @Test
    void accessingAnotherUsersProfileReturns403() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(userService.getUserProfile("user-b", "user-a"))
                .thenThrow(new AccessDeniedException("Not authorized to access this user profile"));

        mockMvc.perform(get("/api/users/user-b")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void validateRequiresValidInternalTokenAndMatchingSubject() throws Exception {
        String token = signToken((RSAPrivateKey) TestJwtConfig.PRIMARY_KEYS.getPrivate(),
                "user-a", ISSUER, List.of(AUDIENCE), Instant.now().plusSeconds(300));

        when(userService.existByUserId("user-a")).thenReturn(true);

        mockMvc.perform(get("/api/users/user-a/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users/user-b/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Internal-Service-Token", "test-internal-secret"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users/user-a/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Internal-Service-Token", "test-internal-secret"))
                .andExpect(status().isOk())
                .andExpect(content().string("true"));
    }
}
