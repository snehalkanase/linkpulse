package com.linkpulse.shared.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Random tokens that prove something by themselves, such as an invitation. Give the token to its
 * owner and store only the hash, so that a stolen database contains nothing usable.
 */
public final class SecretToken {

    private static final int BYTES = 32; // 256 bits
    private static final SecureRandom RANDOM = new SecureRandom();

    private SecretToken() {
    }

    /** 43 characters that can be used in a URL as they are. */
    public static String generate() {
        byte[] bytes = new byte[BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** A fast hash is enough here: unlike a password, a random 256-bit value can't be guessed. */
    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
