package com.fitness.userservice;

import com.fitness.userservice.config.JwtAudienceValidator;
import com.fitness.userservice.models.User;
import com.fitness.userservice.models.UserRole;
import com.fitness.userservice.repository.UserRepository;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(UserIntegrationTests.IntegrationJwtConfig.class)
class UserIntegrationTests {

    private static final String ISSUER = "http://localhost:8181/realms/fitness-app";
    private static final String AUDIENCE = "oauth2-pkce-client";
    private static final String INTERNAL_TOKEN = "test-internal-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @TestConfiguration
    static class IntegrationJwtConfig {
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
        JwtDecoder integrationJwtDecoder() {
            NimbusJwtDecoder decoder = NimbusJwtDecoder
                    .withPublicKey((RSAPublicKey) KEYS.getPublic())
                    .build();
            decoder.setJwtValidator(JwtAudienceValidator.buildValidator(ISSUER, List.of(AUDIENCE), AUDIENCE));
            return decoder;
        }
    }

    @BeforeEach
    void cleanDatabase() {
        userRepository.deleteAll();
    }

    private String signToken(String sub, String email) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(sub)
                .issuer(ISSUER)
                .audience(List.of(AUDIENCE))
                .issueTime(Date.from(Instant.now().minusSeconds(30)))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("email", email)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) IntegrationJwtConfig.KEYS.getPrivate()));
        return jwt.serialize();
    }

    @Test
    void registerPersistsUserAndRetrievesProfileViaMeAndBothIdentifiers() throws Exception {
        String token = signToken("kc-sub-1", "alice@example.com");

        MvcResult created = mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"  ALICE@example.com \",\"firstName\":\"Alice\",\"lastName\":\"Smith\",\"password\":\"ignored\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keycloakId").value("kc-sub-1"))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn();

        JsonNode body = objectMapper.readTree(created.getResponse().getContentAsString());
        String dbId = body.get("id").asString();
        assertNotNull(dbId);

        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(dbId))
                .andExpect(jsonPath("$.keycloakId").value("kc-sub-1"))
                .andExpect(jsonPath("$.password").doesNotExist());

        mockMvc.perform(get("/api/users/kc-sub-1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(dbId));

        mockMvc.perform(get("/api/users/" + dbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keycloakId").value("kc-sub-1"));

        mockMvc.perform(get("/api/users/kc-sub-1/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Internal-Service-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string("true"));
    }

    @Test
    void duplicateSyncIsIdempotentAndCrossAccountEmailReturns409() throws Exception {
        String aliceToken = signToken("kc-alice", "alice@example.com");

        MvcResult first = mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"firstName\":\"Alice\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String firstId = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asString();

        MvcResult second = mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ALICE@example.com\",\"firstName\":\"Alice\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String secondId = objectMapper.readTree(second.getResponse().getContentAsString()).get("id").asString();
        assertEquals(firstId, secondId);
        assertEquals(1, userRepository.count());

        String bobTokenWithAlicesEmail = signToken("kc-bob", "alice@example.com");
        mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobTokenWithAlicesEmail)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void legacyRowWithoutKeycloakIdIsBackfilledOnSyncAndValidated() throws Exception {
        User legacy = userRepository.save(User.builder()
                .email("legacy@example.com")
                .password("legacy-hash")
                .firstName("Legacy")
                .role(UserRole.USER)
                .build());

        String legacyToken = signToken("kc-legacy-sub", "legacy@example.com");

        // Before sync, unlinked legacy UUID cannot be accessed and /validate returns false.
        mockMvc.perform(get("/api/users/" + legacy.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users/kc-legacy-sub/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyToken)
                        .header("X-Internal-Service-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string("false"));

        // Syncing backfills keycloakId onto the existing database row.
        mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"legacy@example.com\",\"lastName\":\"User\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(legacy.getId()))
                .andExpect(jsonPath("$.keycloakId").value("kc-legacy-sub"))
                .andExpect(jsonPath("$.lastName").value("User"))
                .andExpect(jsonPath("$.password").doesNotExist());

        assertEquals(1, userRepository.count());

        mockMvc.perform(get("/api/users/kc-legacy-sub/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyToken)
                        .header("X-Internal-Service-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string("true"));
    }

    @Test
    void missingUserReturns404AndInvalidInputReturns400() throws Exception {
        String token = signToken("kc-missing", "missing@example.com");

        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(post("/api/users/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invalid-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.email").exists());
    }
}
