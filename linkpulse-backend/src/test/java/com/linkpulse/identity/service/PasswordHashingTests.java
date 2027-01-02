package com.linkpulse.identity.service;

import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.shared.exception.UnauthorizedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BUG-01: passwords were stored and compared as plain text. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PasswordHashingTests {

    private static final String PASSWORD = "correct horse";

    /** Signing up sends an email. */
    @MockitoBean
    private MailSender mailSender;

    @Autowired
    private AuthService authService;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = UUID.randomUUID() + "@example.com";

    @BeforeEach
    void register() {
        authService.register(RegisterRequest.builder().email(email).password(PASSWORD).name("P")
                .organizationName("Acme").build(), null);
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

    /** The slower one finds a new hash when it has checked the old one, but the password is still right. */
    @RepeatedTest(3)
    void twoLoginsAtOnceWithAnOlderHashBothWork() throws Exception {
        store("{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD));
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<String> login = () -> {
            start.await();
            return login(PASSWORD);
        };

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (Future<String> result : threads.invokeAll(List.of(login, login))) {
                assertThat(result.get()).isEqualTo(email);
            }
        }
        assertThat(storedPassword()).startsWith("{argon2}");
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
        return authService.login(LoginRequest.builder().email(email).password(password).build(), null)
                .response().getEmail();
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
