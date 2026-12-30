package com.fitness.gateway;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Validates JWT subject, issuer, timestamps, and audience/authorized-party claims.
 */
public class JwtAudienceValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error INVALID_SUBJECT =
            new OAuth2Error("invalid_token", "Token is missing a valid subject claim", null);
    private static final OAuth2Error INVALID_AUDIENCE =
            new OAuth2Error("invalid_token", "Token audience or client is not authorized for this service", null);

    private final List<String> allowedAudiences;
    private final String allowedAzp;

    public JwtAudienceValidator(List<String> allowedAudiences, String allowedAzp) {
        this.allowedAudiences = allowedAudiences == null ? List.of() : allowedAudiences;
        this.allowedAzp = allowedAzp;
    }

    public static OAuth2TokenValidator<Jwt> buildValidator(
            String issuerUri,
            List<String> allowedAudiences,
            String allowedAzp) {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerUri),
                new JwtAudienceValidator(allowedAudiences, allowedAzp)
        );
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        if (!StringUtils.hasText(jwt.getSubject())) {
            return OAuth2TokenValidatorResult.failure(INVALID_SUBJECT);
        }

        List<String> audiences = jwt.getAudience();
        boolean hasAllowedAudience = audiences != null
                && !allowedAudiences.isEmpty()
                && audiences.stream().anyMatch(allowedAudiences::contains);

        if (hasAllowedAudience) {
            return OAuth2TokenValidatorResult.success();
        }

        // Keycloak tokens without a custom audience mapper carry aud=["account"] and azp="<client-id>".
        String azp = jwt.getClaimAsString("azp");
        boolean isDefaultKeycloakClientToken = StringUtils.hasText(allowedAzp)
                && allowedAzp.equals(azp)
                && audiences != null
                && audiences.contains("account");

        if (isDefaultKeycloakClientToken) {
            return OAuth2TokenValidatorResult.success();
        }

        return OAuth2TokenValidatorResult.failure(INVALID_AUDIENCE);
    }
}
