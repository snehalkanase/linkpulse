package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.identity.entity.UserToken.Purpose;
import com.linkpulse.identity.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSender;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/v1/me/password: someone who is logged in chooses a new password (ADR-002). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PasswordChangeTests {

    /** Signing up sends an email. */
    @MockitoBean
    private MailSender mailSender;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserTokenService userTokenService;

    @Autowired
    private TransactionTemplate transaction;

    private final String email = UUID.randomUUID() + "@example.com";

    /** From signing up; this is where the user changes the password. */
    private MockHttpServletResponse session;

    @BeforeEach
    void signUp() throws Exception {
        session = signUp(email);
    }

    @Test
    void onlyTheNewPasswordWorksAfterwards() throws Exception {
        change("password1", "new-password").andExpect(status().isNoContent()).andExpect(content().string(""));

        assertThat(login("password1").getStatus()).isEqualTo(401);
        assertThat(login("new-password").getStatus()).isEqualTo(200);
    }

    /** Whoever knew the old password may be logged in elsewhere. */
    @Test
    void everyOtherSessionOfTheUserEnds() throws Exception {
        MockHttpServletResponse otherDevice = login("password1");
        MockHttpServletResponse otherUser = signUp("other-" + email);

        change("password1", "new-password").andExpect(status().isNoContent());

        assertThat(refresh(otherDevice).getStatus()).as("another device").isEqualTo(401);
        assertThat(refresh(session).getStatus()).as("this device").isEqualTo(200);
        assertThat(refresh(otherUser).getStatus()).as("another user").isEqualTo(200);
    }

    /**
     * Otherwise someone who finds an unlocked laptop could take over the account. Not a 401, because
     * the web app would take that for a session that has ended.
     */
    @Test
    void theCurrentPasswordMustBeRight() throws Exception {
        MockHttpServletResponse otherDevice = login("password1");

        for (String guess : List.of("guess", "PASSWORD1", "new-password")) {
            change(guess, "new-password").andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("Your current password is not correct."));
        }

        assertThat(login("password1").getStatus()).isEqualTo(200);
        assertThat(refresh(otherDevice).getStatus()).isEqualTo(200);
    }

    @Test
    void invalidPasswordsAreRefused() throws Exception {
        for (String password : List.of("", " ".repeat(8), "short12", "x".repeat(129))) {
            change("password1", password).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.newPassword").isNotEmpty())
                    .andExpect(jsonPath("$.errors.length()").value(1));
        }
        for (String password : List.of("", "x".repeat(129))) {
            change(password, "new-password").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.currentPassword").isNotEmpty())
                    .andExpect(jsonPath("$.errors.length()").value(1));
        }

        assertThat(login("password1").getStatus()).isEqualTo(200);
    }

    /** Someone else may have asked for it, and may read the user's email. */
    @Test
    void anOpenResetLinkNoLongerWorks() throws Exception {
        String token = issueToken(Purpose.RESET_PASSWORD);

        change("password1", "new-password").andExpect(status().isNoContent());

        resetWithLink(token, "from-the-link").andExpect(status().isBadRequest());
        assertThat(login("new-password").getStatus()).isEqualTo(200);
    }

    /** They still have to confirm their address. */
    @Test
    void theVerificationLinkStaysValid() throws Exception {
        String token = issueToken(Purpose.VERIFY_EMAIL);

        change("password1", "new-password").andExpect(status().isNoContent());

        mvc.perform(json("/api/v1/auth/verify-email", "{\"token\":\"" + token + "\"}"))
                .andExpect(status().isNoContent());
    }

    /** Someone who logs in with the old password at the very same moment must not stay logged in. */
    @RepeatedTest(5)
    void aLoginAtTheSameMomentDoesNotSurvive() throws Exception {
        List<MockHttpServletResponse> responses = atOnce(
                () -> login("password1"),
                () -> change("password1", "new-password").andReturn().getResponse());

        assertThat(responses.get(1).getStatus()).isEqualTo(204);
        if (responses.get(0).getStatus() == 200) {
            assertThat(refresh(responses.get(0)).getStatus()).isEqualTo(401);
        }
    }

    /** The second one's "current" password is no longer current. */
    @RepeatedTest(3)
    void onlyOneOfTwoChangesAtOnceWorks() throws Exception {
        assertThat(atOnce(() -> change("password1", "first-password").andReturn().getResponse(),
                () -> change("password1", "second-password").andReturn().getResponse()))
                .extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(204, 400);
    }

    /** Whichever comes first makes the other one's proof, the old password or the link, worthless. */
    @RepeatedTest(5)
    void onlyOneOfAChangeAndAResetAtOnceWorks() throws Exception {
        String token = issueToken(Purpose.RESET_PASSWORD);

        List<Integer> statuses = atOnce(() -> change("password1", "changed-password").andReturn().getResponse(),
                () -> resetWithLink(token, "reset-password").andReturn().getResponse())
                .stream().map(MockHttpServletResponse::getStatus).toList();

        assertThat(statuses).containsExactlyInAnyOrder(204, 400);
        boolean changed = statuses.get(0) == 204;
        assertThat(login("changed-password").getStatus()).isEqualTo(changed ? 200 : 401);
        assertThat(login("reset-password").getStatus()).isEqualTo(changed ? 401 : 200);
    }

    /** Their access token is valid until it expires. */
    @Test
    void aDeletedUserGets401() throws Exception {
        jdbc.update("DELETE FROM users WHERE email = ?", email);

        change("password1", "new-password").andExpect(status().isUnauthorized());
    }

    /** @return the token that would be in the email */
    private String issueToken(Purpose purpose) {
        UUID userId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
        return transaction.execute(status -> userTokenService.issue(
                userRepository.findAndLockById(userId).orElseThrow(), purpose, Duration.ofMinutes(30)));
    }

    private ResultActions resetWithLink(String token, String password) throws Exception {
        return mvc.perform(json("/api/v1/auth/password-reset/confirm",
                "{\"token\":\"%s\",\"password\":\"%s\"}".formatted(token, password)));
    }

    private MockHttpServletResponse signUp(String address) throws Exception {
        return mvc.perform(json("/api/v1/auth/register", """
                        {"email":"%s","password":"password1","name":"Ann","organizationName":"Acme"}"""
                        .formatted(address)))
                .andExpect(status().isCreated()).andReturn().getResponse();
    }

    private ResultActions change(String currentPassword, String newPassword) throws Exception {
        return mvc.perform(json("/api/v1/me/password",
                "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(currentPassword, newPassword))
                .header("Authorization", "Bearer " + JsonPath.read(session.getContentAsString(), "$.token")));
    }

    private MockHttpServletResponse login(String password) throws Exception {
        return mvc.perform(json("/api/v1/auth/login",
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))).andReturn().getResponse();
    }

    private MockHttpServletResponse refresh(MockHttpServletResponse loggedIn) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").cookie(loggedIn.getCookie("refresh_token")))
                .andReturn().getResponse();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static List<MockHttpServletResponse> atOnce(Callable<MockHttpServletResponse> first,
                                                        Callable<MockHttpServletResponse> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<MockHttpServletResponse>> results = Stream.of(first, second).map(request -> threads.submit(() -> {
                start.await();
                return request.call();
            })).toList();
            return List.of(results.get(0).get(), results.get(1).get());
        }
    }
}
