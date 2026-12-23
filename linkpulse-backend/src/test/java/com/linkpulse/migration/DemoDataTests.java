package com.linkpulse.migration;

import com.linkpulse.shared.config.PasswordConfig;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The dev profile's demo data loads into a new database, and the logins documented in it work. */
class DemoDataTests extends MigrationTestSupport {

    private final PasswordEncoder encoder = new PasswordConfig().passwordEncoder();

    @Test
    void demoLoginsWorkOnANewDatabase() {
        migrateLikeDevProfile();

        List<String> hashes = db.queryForList("""
                SELECT password_hash FROM users
                 WHERE email IN ('admin@demo.linkpulse.local', 'user@demo.linkpulse.local')""", String.class);
        assertThat(hashes).hasSize(2).allSatisfy(hash -> {
            assertThat(encoder.matches("demo1234", hash)).isTrue();
            // Otherwise the first login of each demo user rewrites it.
            assertThat(encoder.upgradeEncoding(hash)).isFalse();
        });
    }
}
