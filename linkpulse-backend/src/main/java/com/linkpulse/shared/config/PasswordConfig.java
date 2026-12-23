package com.linkpulse.shared.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

/** How passwords are hashed (ADR-002). The "{id}" in front of a stored hash names its algorithm. */
@Configuration
public class PasswordConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        // Argon2id with OWASP's recommended minimum: 19 MiB of memory, 2 passes, 1 thread.
        // To make it stronger later, change these numbers: login upgrades older hashes.
        PasswordEncoder argon2 = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);

        DelegatingPasswordEncoder encoder = new DelegatingPasswordEncoder("argon2",
                Map.of("argon2", argon2, "bcrypt", new BCryptPasswordEncoder()));
        encoder.setDefaultPasswordEncoderForMatches(new NeverMatches());
        return encoder;
    }

    /** For stored values without a known "{id}", such as plain text: a refused login instead of an exception. */
    private static final class NeverMatches implements PasswordEncoder {

        @Override
        public String encode(CharSequence rawPassword) {
            throw new UnsupportedOperationException("Only checks passwords");
        }

        @Override
        public boolean matches(CharSequence rawPassword, String storedValue) {
            return false;
        }
    }
}
