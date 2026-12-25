package com.linkpulse.identity.service;

import com.linkpulse.tenancy.entity.OrgRole;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** Access tokens as described in ADR-002. Decoded with the public key only, like any verifier would. */
class TokenServiceTests {

    private static final RSAKey KEY = newKey();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();
    private static final UUID ORG = UUID.randomUUID();

    private final TokenService tokens = new TokenService(KEY);

    @Test
    void tokenNamesTheUserSessionOrganizationAndRole() {
        Jwt jwt = decoder(KEY).decode(tokens.issueAccessToken(USER, SESSION, ORG, OrgRole.OWNER));

        assertThat(jwt.getSubject()).isEqualTo(USER.toString());
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(SESSION.toString());
        assertThat(jwt.getClaimAsString("org")).isEqualTo(ORG.toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("OWNER");
    }

    /** Anyone holding a token can read it, so nothing else goes in: no email, name or workspace list. */
    @Test
    void tokenContainsNothingElse() {
        Jwt jwt = decoder(KEY).decode(tokens.issueAccessToken(USER, SESSION, ORG, OrgRole.MEMBER));

        assertThat(jwt.getClaims()).containsOnlyKeys("sub", "sid", "org", "roles", "iat", "exp");
    }

    @Test
    void tokenExpiresAfterFifteenMinutes() {
        Jwt jwt = decoder(KEY).decode(tokens.issueAccessToken(USER, SESSION, ORG, OrgRole.MEMBER));

        assertThat(jwt.getIssuedAt()).isCloseTo(Instant.now(), within(Duration.ofSeconds(10)));
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void headerNamesTheAlgorithmAndTheSigningKey() {
        Jwt jwt = decoder(KEY).decode(tokens.issueAccessToken(USER, SESSION, ORG, OrgRole.MEMBER));

        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsEntry("kid", KEY.getKeyID());
    }

    @Test
    void anotherKeyDoesNotAcceptTheToken() {
        String token = tokens.issueAccessToken(USER, SESSION, ORG, OrgRole.MEMBER);

        assertThat(token).isNotBlank();
        assertThatThrownBy(() -> decoder(newKey()).decode(token))
                .isInstanceOf(BadJwtException.class)
                .hasMessageContaining("signature");
    }

    private static JwtDecoder decoder(RSAKey key) {
        try {
            return NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
        } catch (JOSEException e) {
            throw new AssertionError(e);
        }
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
        } catch (JOSEException e) {
            throw new AssertionError(e);
        }
    }
}
