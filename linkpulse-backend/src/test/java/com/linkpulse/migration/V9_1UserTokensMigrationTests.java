package com.linkpulse.migration;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tokens that are emailed to a user (ADR-002), and whether their address is confirmed. */
class V9_1UserTokensMigrationTests extends MigrationTestSupport {

    /** Nobody who could create links before is stopped, and nobody is called verified without a reason. */
    @Test
    void existingUsersKeepTheirStateAndUnknownMeansUnverified() {
        migrateTo("9");
        UUID verified = addUser("verified@acme.test", true);
        UUID unverified = addUser("unverified@acme.test", false);
        UUID unknown = addUser("unknown@acme.test", null);

        migrateTo("9.1");

        assertThat(isVerified(verified)).isTrue();
        assertThat(isVerified(unverified)).isFalse();
        assertThat(isVerified(unknown)).isFalse();
        assertThatThrownBy(() -> addUser("new@acme.test", null))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("is_verified");
    }

    @Test
    void aNewTokenIsNotUsed() {
        migrateTo("9.1");
        UUID user = addUser("ann@acme.test", false);

        addToken(user, "VERIFY_EMAIL", newHash());

        assertThat(db.queryForMap("SELECT * FROM user_tokens"))
                .containsEntry("user_id", user)
                .containsEntry("purpose", "VERIFY_EMAIL")
                .containsEntry("used_at", null)
                .doesNotContainEntry("created_at", null);
    }

    /** A stolen database must not contain usable tokens, so only a SHA-256 hash fits in the column. */
    @Test
    void anythingButAHashIsRejected() {
        migrateTo("9.1");
        UUID user = addUser("ann@acme.test", false);

        for (String notAHash : List.of("q83vEjRWeJCrze8SNFZ4kKvN7xI0VniQq83vEjRWeJA", "A".repeat(64), "")) {
            assertThatThrownBy(() -> addToken(user, "VERIFY_EMAIL", notAHash))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("chk_user_tokens_hash");
        }
    }

    /** Otherwise the link in an older email would still work. */
    @Test
    void aUserHasOneTokenPerPurpose() {
        migrateTo("9.1");
        UUID ann = addUser("ann@acme.test", false);
        String hash = newHash();
        addToken(ann, "VERIFY_EMAIL", hash);

        assertThatThrownBy(() -> addToken(ann, "VERIFY_EMAIL", newHash()))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_user_tokens_user_purpose");
        addToken(ann, "RESET_PASSWORD", newHash());

        UUID bob = addUser("bob@acme.test", false);
        assertThatThrownBy(() -> addToken(bob, "VERIFY_EMAIL", hash))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_user_tokens_hash");
        assertThatThrownBy(() -> addToken(bob, "SOMETHING", newHash()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_user_tokens_purpose");
    }

    @Test
    void everythingButTheUseIsRequired() {
        migrateTo("9.1");
        addToken(addUser("ann@acme.test", false), "VERIFY_EMAIL", newHash());

        for (String column : List.of("user_id", "purpose", "token_hash", "expires_at", "created_at")) {
            assertThatThrownBy(() -> db.update("UPDATE user_tokens SET " + column + " = NULL"))
                    .as(column).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("\"" + column + "\"");
        }
    }

    @Test
    void tokensGoWithTheirUser() {
        migrateTo("9.1");
        UUID user = addUser("ann@acme.test", false);
        addToken(user, "VERIFY_EMAIL", newHash());

        db.update("DELETE FROM users WHERE id = ?", user);

        assertThat(db.queryForObject("SELECT count(*) FROM user_tokens", Integer.class)).isZero();
    }

    private UUID addUser(String email, Boolean verified) {
        UUID org = db.queryForObject("INSERT INTO organizations (name) VALUES ('Acme') RETURNING id", UUID.class);
        return db.queryForObject("""
                INSERT INTO users (organization_id, name, email, password_hash, role, is_verified)
                VALUES (?, 'Ann', ?, 'x', 'USER', ?) RETURNING id""", UUID.class, org, email, verified);
    }

    private void addToken(UUID user, String purpose, String hash) {
        db.update("""
                INSERT INTO user_tokens (user_id, purpose, token_hash, expires_at)
                VALUES (?, ?, ?, now() + interval '1 day')""", user, purpose, hash);
    }

    private boolean isVerified(UUID user) {
        return db.queryForObject("SELECT is_verified FROM users WHERE id = ?", Boolean.class, user);
    }

    /** 64 lower-case hex digits, like a SHA-256 hash. */
    private static String newHash() {
        return (UUID.randomUUID() + "" + UUID.randomUUID()).replace("-", "");
    }
}
