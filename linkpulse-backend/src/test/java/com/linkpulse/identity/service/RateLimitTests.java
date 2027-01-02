package com.linkpulse.identity.service;

import com.linkpulse.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSender;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Login, sign-up, verification emails, password resets and password changes allow 5 attempts a minute
 * per IP address and account (ADR-002).
 */
@SpringBootTest(properties = "app.auth-attempts-per-minute=5")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RateLimitTests {

    private static final AtomicInteger LAST_IP = new AtomicInteger();

    /** Signing up sends an email. */
    @MockitoBean
    private MailSender mailSender;

    @Autowired
    private MockMvc mvc;

    /** Someone trying one common password on many accounts. */
    @Test
    void theSixthLoginFromOneAddressIsRefused() throws Exception {
        String ip = newIp();
        for (int i = 0; i < 5; i++) {
            assertThat(login(ip, newEmail(), "guess").getStatus()).isEqualTo(401);
        }

        expectTooMany(login(ip, newEmail(), "guess"));

        assertThat(login(newIp(), newEmail(), "guess").getStatus()).as("another address").isEqualTo(401);
    }

    /** Someone guessing one account's password from many addresses. Even the right guess must not get in. */
    @Test
    void theSixthLoginForOneEmailIsRefused() throws Exception {
        String email = newEmail();
        assertThat(register(newIp(), email).getStatus()).isEqualTo(201);
        for (int i = 0; i < 5; i++) {
            // Accounts ignore upper and lower case, so the limit has to as well.
            assertThat(login(newIp(), i % 2 == 0 ? email : email.toUpperCase(), "guess").getStatus()).isEqualTo(401);
        }

        expectTooMany(login(newIp(), email, "password1"));

        assertThat(login(newIp(), newEmail(), "guess").getStatus()).as("another email").isEqualTo(401);
    }

    /** Someone creating accounts in bulk. */
    @Test
    void theSixthSignUpFromOneAddressIsRefused() throws Exception {
        String ip = newIp();
        for (int i = 0; i < 5; i++) {
            assertThat(register(ip, newEmail()).getStatus()).isEqualTo(201);
        }

        expectTooMany(register(ip, newEmail()));

        assertThat(login(ip, newEmail(), "guess").getStatus()).as("login is counted separately").isEqualTo(401);
    }

    /** Or anyone could fill a mailbox: the address may not be theirs. */
    @Test
    void theSixthVerificationEmailIsRefused() throws Exception {
        String session = register(newIp(), newEmail()).getContentAsString();
        for (int i = 0; i < 5; i++) {
            assertThat(sendVerificationEmail(newIp(), session).getStatus()).isEqualTo(204);
        }

        expectTooMany(sendVerificationEmail(newIp(), session));

        String someoneElse = register(newIp(), newEmail()).getContentAsString();
        assertThat(sendVerificationEmail(newIp(), someoneElse).getStatus()).as("another account").isEqualTo(204);
    }

    /** The same for an address without an account, or the limit would tell the two apart. */
    @Test
    void theSixthPasswordResetForOneEmailIsRefused() throws Exception {
        String known = newEmail();
        assertThat(register(newIp(), known).getStatus()).isEqualTo(201);
        for (String email : List.of(known, newEmail())) {
            for (int i = 0; i < 5; i++) {
                assertThat(requestPasswordReset(newIp(), email).getStatus()).isEqualTo(202);
            }
            expectTooMany(requestPasswordReset(newIp(), email));
        }
    }

    /** Or someone at an unlocked laptop could guess the current password. */
    @Test
    void theSixthPasswordChangeIsRefused() throws Exception {
        String session = register(newIp(), newEmail()).getContentAsString();
        for (int i = 0; i < 5; i++) {
            assertThat(changePassword(newIp(), session, "guess").getStatus()).isEqualTo(400);
        }

        expectTooMany(changePassword(newIp(), session, "password1"));

        String someoneElse = register(newIp(), newEmail()).getContentAsString();
        assertThat(changePassword(newIp(), someoneElse, "password1").getStatus()).as("another account").isEqualTo(204);
    }

    /** The web app calls these by itself, and they can't be used to guess passwords. */
    @Test
    void refreshAndLogoutAreNotLimited() throws Exception {
        String ip = newIp();
        for (int i = 0; i < 6; i++) {
            assertThat(send(ip, "refresh", "").getStatus()).isEqualTo(401);
            assertThat(send(ip, "logout", "").getStatus()).isEqualTo(204);
        }
    }

    /** Otherwise an attacker could find out who has an account. */
    @Test
    void unknownEmailAndWrongPasswordGetTheSameAnswer() throws Exception {
        String email = newEmail();
        register(newIp(), email);

        MockHttpServletResponse wrongPassword = login(newIp(), email, "guess");
        MockHttpServletResponse unknownEmail = login(newIp(), newEmail(), "guess");

        assertThat(unknownEmail.getStatus()).isEqualTo(wrongPassword.getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getContentAsString()).isEqualTo(wrongPassword.getContentAsString());
    }

    private static void expectTooMany(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getContentAsString()).contains("Too many attempts. Please try again later.");
        assertThat(Integer.parseInt(response.getHeader("Retry-After"))).isBetween(1, 60);
        assertThat(response.getCookies()).isEmpty();
    }

    private MockHttpServletResponse login(String ip, String email, String password) throws Exception {
        return send(ip, "login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private MockHttpServletResponse register(String ip, String email) throws Exception {
        return send(ip, "register", """
                {"email":"%s","password":"password1","name":"R","organizationName":"Limits"}"""
                .formatted(email));
    }

    private MockHttpServletResponse requestPasswordReset(String ip, String email) throws Exception {
        return send(ip, "password-reset", "{\"email\":\"" + email + "\"}");
    }

    private MockHttpServletResponse sendVerificationEmail(String ip, String session) throws Exception {
        return sendLoggedIn(ip, session, "verification-email", "");
    }

    private MockHttpServletResponse changePassword(String ip, String session, String currentPassword) throws Exception {
        return sendLoggedIn(ip, session, "password",
                "{\"currentPassword\":\"" + currentPassword + "\",\"newPassword\":\"new-password\"}");
    }

    private MockHttpServletResponse sendLoggedIn(String ip, String session, String action, String body) throws Exception {
        return mvc.perform(post("/api/v1/me/" + action).with(request -> {
            request.setRemoteAddr(ip);
            return request;
        }).header("Authorization", "Bearer " + JsonPath.read(session, "$.token"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    private MockHttpServletResponse send(String ip, String action, String body) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + action).with(request -> {
            request.setRemoteAddr(ip);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    private static String newEmail() {
        return UUID.randomUUID() + "@example.com";
    }

    private static String newIp() {
        return "198.51.100." + LAST_IP.incrementAndGet();
    }
}
