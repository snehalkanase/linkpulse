package com.linkpulse.identity.service;

import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.entity.Role;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BUG-01: passwords were stored and compared as plain text. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PasswordHashingTests {

    private static final String PASSWORD = "correct horse";

    @Autowired
    private AuthService authService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = UUID.randomUUID() + "@example.com";

    @BeforeEach
    void register() {
        Organization org = new Organization();
        org.setName("Passwords");
        org.setCode("PW" + UUID.randomUUID().toString().substring(0, 8));
        organizationService.createOrganization(org);
        authService.register(RegisterRequest.builder().email(email).password(PASSWORD).name("P")
                .organizationCode(org.getCode()).role(Role.USER).build());
    }

    @Test
    void registrationStoresAnArgon2idHash() {
        assertThat(storedPassword()).startsWith("{argon2}$argon2id$").doesNotContain(PASSWORD);
    }

    @Test
    void onlyTheRightPasswordLogsIn() {
        assertThat(login(PASSWORD)).isEqualTo(email);
        assertRefused("Correct horse");
    }

    /** Otherwise anyone who saw the database could log in without cracking anything. */
    @Test
    void theStoredHashIsNotAPassword() {
        assertRefused(storedPassword());
    }

    @Test
    void anOlderBcryptHashStillWorksAndIsUpgradedAtLogin() {
        store("{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD));

        assertRefused("wrong");
        assertThat(storedPassword()).startsWith("{bcrypt}");

        assertThat(login(PASSWORD)).isEqualTo(email);
        assertThat(storedPassword()).startsWith("{argon2}");
        assertThat(login(PASSWORD)).isEqualTo(email);
    }

    @Test
    void anUpToDateHashIsNotRewrittenAtLogin() {
        String before = storedPassword();

        login(PASSWORD);

        assertThat(storedPassword()).isEqualTo(before);
    }

    /** Refused like a wrong password, not a 500, and never compared as plain text. */
    @Test
    void aPlainTextValueInTheDatabaseIsRefused() {
        store(PASSWORD);

        assertRefused(PASSWORD);
    }

    private String login(String password) {
        return authService.login(LoginRequest.builder().email(email).password(password).build()).getEmail();
    }

    private void assertRefused(String password) {
        assertThatThrownBy(() -> login(password))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid email or password");
    }

    private String storedPassword() {
        return jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
    }

    private void store(String passwordHash) {
        jdbc.update("UPDATE users SET password_hash = ? WHERE email = ?", passwordHash, email);
    }
}
