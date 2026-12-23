package db.migration;

import com.linkpulse.shared.config.PasswordConfig;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * V7: hashes the passwords that were stored as plain text (BUG-01). Users keep their password.
 * In Java because Postgres has no Argon2. Flyway finds it by its package and name, next to the
 * SQL migrations in src/main/resources/db/migration.
 */
public class V7__Hash_plaintext_passwords extends BaseJavaMigration {

    /** Looks for a whole hash, not just "{id}": a plain-text password may start with that too. */
    private static final String SELECT_PLAIN_TEXT = """
            SELECT id, password_hash
              FROM users
             WHERE password_hash !~ '^\\{argon2\\}\\$argon2id\\$'
               AND password_hash !~ '^\\{bcrypt\\}\\$2[aby]\\$'
            """;

    @Override
    public void migrate(Context context) throws SQLException {
        PasswordEncoder encoder = new PasswordConfig().passwordEncoder();

        Map<UUID, String> passwords = new LinkedHashMap<>();
        try (Statement select = context.getConnection().createStatement();
             ResultSet rows = select.executeQuery(SELECT_PLAIN_TEXT)) {
            while (rows.next()) {
                passwords.put(rows.getObject("id", UUID.class), rows.getString("password_hash"));
            }
        }

        try (PreparedStatement update = context.getConnection()
                .prepareStatement("UPDATE users SET password_hash = ? WHERE id = ?")) {
            for (Map.Entry<UUID, String> user : passwords.entrySet()) {
                update.setString(1, encoder.encode(user.getValue()));
                update.setObject(2, user.getKey());
                update.executeUpdate();
            }
        }
    }
}
