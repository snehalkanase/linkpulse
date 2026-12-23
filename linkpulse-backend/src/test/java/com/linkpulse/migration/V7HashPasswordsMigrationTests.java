package com.linkpulse.migration;

import com.linkpulse.shared.config.PasswordConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs V1–V6 on a fresh database, inserts users with plain-text passwords, then applies V7 (BUG-01). */
class V7HashPasswordsMigrationTests extends MigrationTestSupport {

    private final PasswordEncoder encoder = new PasswordConfig().passwordEncoder();
    private UUID org;

    @BeforeEach
    void migrateToV6() {
        migrateTo("6");
        org = db.queryForObject("INSERT INTO organizations (name, code) VALUES ('Acme', 'ACME') RETURNING id",
                UUID.class);
    }

    @Test
    void plainTextPasswordsAreHashedAndKeepWorking() {
        // The last three: an unknown prefix, a known prefix without a hash, and a bare hash.
        // The old code compared all of these as they are, so they are what the user types.
        List<String> passwords = List.of("demo1234", "pässwörd ✓", "", "{noop}secret", "{bcrypt}secret",
                new BCryptPasswordEncoder(4).encode("other"));
        for (int i = 0; i < passwords.size(); i++) {
            insertUser("user" + i, passwords.get(i));
        }

        migrateTo("7");

        for (int i = 0; i < passwords.size(); i++) {
            String stored = storedPassword("user" + i);
            assertThat(stored).startsWith("{argon2}$argon2id$");
            assertThat(encoder.matches(passwords.get(i), stored)).as(passwords.get(i)).isTrue();
        }
    }

    @Test
    void existingHashesAreLeftAlone() {
        String argon2 = encoder.encode("one");
        String bcrypt = "{bcrypt}" + new BCryptPasswordEncoder(4).encode("two");
        insertUser("argon2", argon2);
        insertUser("bcrypt", bcrypt);

        migrateTo("7");

        assertThat(storedPassword("argon2")).isEqualTo(argon2);
        assertThat(storedPassword("bcrypt")).isEqualTo(bcrypt);
    }

    private void insertUser(String email, String password) {
        db.update("INSERT INTO users (organization_id, name, email, password_hash, role) VALUES (?, ?, ?, ?, 'USER')",
                org, email, email, password);
    }

    private String storedPassword(String email) {
        return db.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
    }
}
