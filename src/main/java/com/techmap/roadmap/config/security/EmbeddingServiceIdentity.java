package com.techmap.roadmap.config.security;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** Verifier for the ingest service only; never uses the gateway-trusting decoder. */
public final class EmbeddingServiceIdentity {
    private EmbeddingServiceIdentity() {}

    public static OAuth2TokenValidator<Jwt> validator(String issuer, String clientId, String serviceSubject) {
        if (issuer == null || issuer.isBlank() || clientId == null || clientId.isBlank()
                || serviceSubject == null || serviceSubject.isBlank()) {
            throw new IllegalArgumentException("Embedding service issuer, client ID and subject are required");
        }
        OAuth2TokenValidator<Jwt> serviceIdentity = jwt -> {
            String scope = jwt.getClaimAsString("scope");
            boolean allowed = jwt.getExpiresAt() != null && clientId.equals(jwt.getClaimAsString("azp")) && serviceSubject.equals(jwt.getSubject())
                    && scope != null && java.util.Arrays.asList(scope.split("\\s+")).contains("embedding-source:read");
            return allowed ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Missing embedding service identity or scope", null));
        };
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), serviceIdentity);
    }

    public static NimbusJwtDecoder decoder(String jwkSetUri, String issuer, String clientId, String serviceSubject) {
        if (jwkSetUri == null || jwkSetUri.isBlank()) {
            throw new IllegalArgumentException("Embedding service JWK set URI is required");
        }
        var result = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        result.setJwtValidator(validator(issuer, clientId, serviceSubject));
        return result;
    }
}
