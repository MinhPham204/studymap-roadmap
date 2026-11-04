package com.techmap.roadmap;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.techmap.roadmap.config.security.EmbeddingServiceIdentity;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddingServiceIdentityTest {
    private static KeyPair trusted;
    private static KeyPair attacker;
    private static NimbusJwtDecoder decoder;

    @BeforeAll static void setup() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        trusted = generator.generateKeyPair();
        attacker = generator.generateKeyPair();
        decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) trusted.getPublic()).build();
        decoder.setJwtValidator(EmbeddingServiceIdentity.validator("https://issuer.example/realms/demo", "ai-ingest", "service-account"));
    }

    private String token(KeyPair key, String issuer, String client, String scope, Instant expires) throws Exception {
        return tokenWithSubject(key, issuer, client, scope, expires, "service-account");
    }

    private String tokenWithSubject(KeyPair key, String issuer, String client, String scope, Instant expires, String subject) throws Exception {
        var builder = new JWTClaimsSet.Builder().issuer(issuer).subject(subject)
                .claim("azp", client).claim("scope", scope)
                .issueTime(Date.from(Instant.now().minusSeconds(10)));
        if (expires != null) builder.expirationTime(Date.from(expires));
        var claims = builder.build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) key.getPrivate()));
        return jwt.serialize();
    }

    @Test void acceptsOnlySignedServiceTokenWithExpectedIssuerAndScope() throws Exception {
        String issuer = "https://issuer.example/realms/demo";
        Instant valid = Instant.now().plusSeconds(300);
        assertThat(decoder.decode(token(trusted, issuer, "ai-ingest", "openid embedding-source:read", valid)).getSubject()).isEqualTo("service-account");
        assertThatThrownBy(() -> decoder.decode(token(attacker, issuer, "ai-ingest", "embedding-source:read", valid))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(trusted, "https://wrong.example", "ai-ingest", "embedding-source:read", valid))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(trusted, issuer, "browser", "embedding-source:read", valid))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(tokenWithSubject(trusted, issuer, "ai-ingest", "embedding-source:read", valid, "different-user"))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(trusted, issuer, "ai-ingest", "openid", valid))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(trusted, issuer, "ai-ingest", "embedding-source:read", null))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(trusted, issuer, "ai-ingest", "embedding-source:read", Instant.now().minusSeconds(300)))).isInstanceOf(JwtException.class);
    }
}
