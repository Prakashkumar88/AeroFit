package com.fitness.gateway;

import com.fitness.gateway.user.UserService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri:http://localhost:8181/realms/fitness-app/protocol/openid-connect/certs}")
    private String jwkSetUri;

    @Value("${app.security.jwt.issuer-uri:http://localhost:8181/realms/fitness-app}")
    private String issuerUri;

    @Value("${app.security.jwt.allowed-audiences:oauth2-pkce-client}")
    private List<String> allowedAudiences;

    @Value("${app.security.jwt.allowed-azp:oauth2-pkce-client}")
    private String allowedAzp;

    @Value("${app.cors.allowed-origins:http://localhost:5173}")
    private List<String> allowedOrigins;

    @Bean
    public SecurityWebFilterChain springSecurityFilterChain(
            ServerHttpSecurity http,
            UserService userService,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        KeycloakUserSyncFilter syncFilter = new KeycloakUserSyncFilter(userService);
        ObjectMapper objectMapper = objectMapperProvider.getIfAvailable(JsonMapper::new);

        return http
                // CSRF disabled because the gateway routes stateless REST APIs using Authorization Bearer JWTs (no session cookies).
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .cors(Customizer.withDefaults())
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((exchange, ex) -> GatewaySecurityErrorWriter.write(
                                exchange, objectMapper, HttpStatus.UNAUTHORIZED, "Authentication required", true))
                        .accessDeniedHandler((exchange, ex) -> GatewaySecurityErrorWriter.write(
                                exchange, objectMapper, HttpStatus.FORBIDDEN, "Access denied", false))
                )
                .authorizeExchange(exchange -> exchange
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // Internal health probes only (reverse proxy blocks /actuator/* externally; gateway exposes no /actuator routes).
                        .pathMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .pathMatchers("/actuator/**").denyAll()
                        // Internal user-service validation endpoint must never be publicly accessible via gateway.
                        .pathMatchers("/api/users/*/validate").denyAll()
                        .anyExchange().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint((exchange, ex) -> GatewaySecurityErrorWriter.write(
                                exchange, objectMapper, HttpStatus.UNAUTHORIZED, "Invalid or expired bearer token", true))
                        .jwt(Customizer.withDefaults())
                )
                .addFilterAfter(syncFilter, SecurityWebFiltersOrder.AUTHORIZATION)
                .build();
    }

    @Bean
    public ReactiveJwtDecoder reactiveJwtDecoder() {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(JwtAudienceValidator.buildValidator(issuerUri, allowedAudiences, allowedAzp));
        return decoder;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> cleanOrigins = allowedOrigins.stream()
                .map(String::trim)
                .map(origin -> origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin)
                .filter(origin -> !origin.isEmpty() && !"*".equals(origin))
                .toList();
        config.setAllowedOrigins(cleanOrigins);
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", KeycloakUserSyncFilter.CORRELATION_ID_HEADER));
        config.setExposedHeaders(List.of(KeycloakUserSyncFilter.CORRELATION_ID_HEADER));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
