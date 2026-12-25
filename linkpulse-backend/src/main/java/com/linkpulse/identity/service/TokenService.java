package com.linkpulse.identity.service;

import com.linkpulse.tenancy.entity.OrgRole;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Issues access tokens (ADR-002): signed, not encrypted, so anyone who holds one can read it. */
@Service
public class TokenService {

    /** Short, because an access token can't be revoked. */
    public static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(15);

    private final JwtEncoder encoder;

    public TokenService(RSAKey signingKey) {
        this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signingKey)));
    }

    /**
     * @param sessionId the login this token belongs to; it will be the refresh-token family
     * @param role      only a hint for clients. What the user may do is checked against the
     *                  memberships in the database, so a removed member loses access at once
     */
    public String issueAccessToken(UUID userId, UUID sessionId, UUID organizationId, OrgRole role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(userId.toString())
                .claim("sid", sessionId.toString())
                .claim("org", organizationId.toString())
                .claim("roles", List.of(role.name()))
                .issuedAt(now)
                .expiresAt(now.plus(ACCESS_TOKEN_LIFETIME))
                .build();

        // The encoder adds the key id ("kid") to the header.
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
