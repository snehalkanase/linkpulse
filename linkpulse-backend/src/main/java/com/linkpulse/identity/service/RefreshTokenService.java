package com.linkpulse.identity.service;

import com.linkpulse.identity.entity.RefreshToken;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/** Refresh tokens (ADR-002): random values that mean nothing by themselves, looked up by their hash. */
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    public static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(30);

    private static final int TOKEN_BYTES = 32; // 256 bits

    private final RefreshTokenRepository refreshTokenRepository;
    private final SecureRandom random = new SecureRandom();

    /** @return the token itself; this is the only moment it is known, because only its hash is stored */
    @Transactional
    public String issue(User user, UUID familyId, String userAgent) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshToken stored = new RefreshToken();
        stored.setUser(user);
        stored.setFamilyId(familyId);
        stored.setTokenHash(hash(token));
        stored.setExpiresAt(Instant.now().plus(REFRESH_TOKEN_LIFETIME));
        stored.setUserAgent(userAgent);
        refreshTokenRepository.save(stored);
        return token;
    }

    /** A fast hash is enough here: unlike a password, a random 256-bit value can't be guessed. */
    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
