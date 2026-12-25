package com.linkpulse.shared.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

/**
 * The RSA key pair that signs (private half) and verifies (public half) access tokens, ADR-002.
 * Never log the {@link RSAKey}: its toString() contains the private key.
 */
@Slf4j
@Configuration
public class JwtKeyConfig {

    private static final String NAME = "app.jwt-private-key (JWT_PRIVATE_KEY)";
    private static final String BEGIN = "-----BEGIN PRIVATE KEY-----";
    private static final String END = "-----END PRIVATE KEY-----";
    private static final int MIN_KEY_BITS = 2048;

    /** Where a throwaway key is fine: the dev profile, and tests, which run without a profile. */
    private static final Profiles MAY_GENERATE = Profiles.of("(dev | default) & !prod");

    @Bean
    public RSAKey jwtSigningKey(AppProperties properties, Environment environment) throws JOSEException {
        String pem = properties.jwtPrivateKey();
        if (pem != null && !pem.isBlank()) {
            return parse(pem);
        }
        if (!environment.acceptsProfiles(MAY_GENERATE)) {
            throw new IllegalStateException(NAME + " must be set");
        }
        log.warn("JWT_PRIVATE_KEY is not set: signing access tokens with a new key, so a restart logs everyone out");
        return new RSAKeyGenerator(MIN_KEY_BITS)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .keyIDFromThumbprint(true)
                .generate();
    }

    /** Accepts only RS256 tokens signed with our key that haven't expired (allowing 60 seconds of clock difference). */
    @Bean
    public JwtDecoder jwtDecoder(RSAKey jwtSigningKey) throws JOSEException {
        return NimbusJwtDecoder.withPublicKey(jwtSigningKey.toRSAPublicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
    }

    /** Only the private key is configured: it contains the public one, so the two can't be mixed up. */
    private static RSAKey parse(String configured) throws JOSEException {
        String pem = configured.replace("\\n", "\n").strip();
        if (pem.startsWith("-----BEGIN RSA PRIVATE KEY-----")) {
            throw new IllegalStateException(NAME + " is in the old PKCS#1 format;"
                    + " convert it with: openssl pkcs8 -topk8 -nocrypt -in old.pem");
        }
        if (!pem.startsWith(BEGIN) || !pem.endsWith(END)) {
            throw new IllegalStateException(NAME + " must be a PEM private key, starting with " + BEGIN);
        }

        RSAPrivateCrtKey privateKey;
        RSAPublicKey publicKey;
        try {
            byte[] der = Base64.getMimeDecoder().decode(pem.substring(BEGIN.length(), pem.length() - END.length()));
            KeyFactory rsa = KeyFactory.getInstance("RSA");
            privateKey = (RSAPrivateCrtKey) rsa.generatePrivate(new PKCS8EncodedKeySpec(der));
            publicKey = (RSAPublicKey) rsa.generatePublic(
                    new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
        } catch (GeneralSecurityException | IllegalArgumentException | ClassCastException e) {
            throw new IllegalStateException(NAME + " is not a valid RSA private key", e);
        }
        if (privateKey.getModulus().bitLength() < MIN_KEY_BITS) {
            throw new IllegalStateException(NAME + " must be at least " + MIN_KEY_BITS + " bits long");
        }

        // The key id is a fingerprint of the key, so every instance derives the same one.
        return new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .keyIDFromThumbprint()
                .build();
    }
}
