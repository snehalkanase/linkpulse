package com.linkpulse.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The refresh_tokens table (ADR-002). */
class V8RefreshTokensMigrationTests extends MigrationTestSupport {

    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);

    private UUID user;

    @BeforeEach
    void migrateAndAddAUser() {
        migrateTo("8");
        UUID org = db.queryForObject("INSERT INTO organizations (name, code) VALUES ('Acme', 'ACME') RETURNING id",
                UUID.class);
        user = db.queryForObject("""
                INSERT INTO users (organization_id, name, email, password_hash, role)
                VALUES (?, 'Ann', 'ann@acme.test', 'x', 'USER') RETURNING id""", UUID.class, org);
    }

    @Test
    void aNewTokenIsNeitherRevokedNorReplaced() {
        UUID token = insertToken(HASH_A);

        assertThat(db.queryForMap("SELECT * FROM refresh_tokens WHERE id = ?", token))
                .containsEntry("user_id", user)
                .containsEntry("revoked_at", null)
                .containsEntry("replaced_by", null)
                .doesNotContainEntry("created_at", null);
    }

    /** A stolen database must not contain usable tokens, so only a SHA-256 hash fits in the column. */
    @Test
    void anythingButAHashIsRejected() {
        for (String notAHash : List.of("q83vEjRWeJCrze8SNFZ4kKvN7xI0VniQq83vEjRWeJA", "A".repeat(64), "")) {
            assertThatThrownBy(() -> insertToken(notAHash))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("chk_refresh_tokens_hash");
        }
    }

    @Test
    void aHashIsStoredOnlyOnce() {
        insertToken(HASH_A);

        assertThatThrownBy(() -> insertToken(HASH_A))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_refresh_tokens_hash");
    }

    /** Tokens that replaced each other point at one another, which must not block deleting the account. */
    @Test
    void deletingAUserDeletesTheirTokens() {
        UUID first = insertToken(HASH_A);
        UUID second = insertToken(HASH_B);
        db.update("UPDATE refresh_tokens SET revoked_at = now(), replaced_by = ? WHERE id = ?", second, first);

        db.update("DELETE FROM users WHERE id = ?", user);

        assertThat(db.queryForObject("SELECT count(*) FROM refresh_tokens", Integer.class)).isZero();
    }

    /** Revoking a family or all of a user's sessions, and clearing out expired tokens. */
    @Test
    void lookupsOtherThanByHashAreIndexed() {
        List<String> indexes = db.queryForList(
                "SELECT indexdef FROM pg_indexes WHERE tablename = 'refresh_tokens'", String.class);

        for (String column : List.of("user_id", "family_id", "expires_at", "replaced_by")) {
            assertThat(indexes).as(column).anyMatch(index -> index.contains("(" + column + ")"));
        }
    }

    private UUID insertToken(String hash) {
        return db.queryForObject("""
                INSERT INTO refresh_tokens (user_id, family_id, token_hash, expires_at, user_agent)
                VALUES (?, ?, ?, now() + interval '30 days', 'Firefox') RETURNING id""",
                UUID.class, user, UUID.randomUUID(), hash);
    }
}
