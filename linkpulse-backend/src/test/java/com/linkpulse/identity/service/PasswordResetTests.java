package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Choosing a new password with a link in an email (ADR-002). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PasswordResetTests {

    private static final Pattern LINK = Pattern.compile("http://localhost:3000/reset-password/([A-Za-z0-9_-]{43})\\s");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private ThreadPoolTaskExecutor backgroundTasks;

    @MockitoBean
    private MailSender mailSender;

    private final List<SimpleMailMessage> emails = new CopyOnWriteArrayList<>();
    private final String email = UUID.randomUUID() + "@example.com";

    /** From signing up; the user is logged in. */
    private MockHttpServletResponse session;
    private String verificationEmail;

    @BeforeEach
    void signUp() throws Exception {
        catchEmails();
        session = signUp(email);
        verificationEmail = emails.remove(0).getText();
    }

    // Asking for the email

    /** Otherwise anyone could find out who has an account. */
    @Test
    void theAnswerDoesNotTellWhetherThereIsAnAccount() throws Exception {
        for (String address : List.of(email, "nobody-" + email)) {
            requestReset(address).andExpect(status().isAccepted()).andExpect(content().string(""));
        }

        waitForBackgroundTasks();
        assertThat(emails).singleElement().satisfies(sent -> assertThat(sent.getTo()).containsExactly(email));
    }

    /** Sending an email takes long enough to measure, so that must not happen before the answer either. */
    @Test
    void theAnswerDoesNotWaitForTheEmail() throws Exception {
        CountDownLatch answered = new CountDownLatch(1);
        CompletableFuture<Boolean> sentAfterTheAnswer = new CompletableFuture<>();
        doAnswer(call -> sentAfterTheAnswer.complete(answered.await(5, TimeUnit.SECONDS)))
                .when(mailSender).send(any(SimpleMailMessage.class));

        requestReset(email).andExpect(status().isAccepted());
        answered.countDown();

        assertThat(sentAfterTheAnswer.get()).isTrue();
    }

    @Test
    void aFailedEmailIsNotReportedEither() throws Exception {
        doThrow(new MailSendException("down")).when(mailSender).send(any(SimpleMailMessage.class));
        requestReset(email).andExpect(status().isAccepted());
        waitForBackgroundTasks();

        catchEmails();
        reset(tokenFromNewEmail(), "new-password").andExpect(status().isNoContent());
    }

    @Test
    void theEmailContainsALinkAndNothingTheUserTyped() throws Exception {
        String token = tokenFromNewEmail();

        SimpleMailMessage sent = emails.get(0);
        assertThat(sent.getTo()).containsExactly(email);
        assertThat(sent.getSubject() + sent.getText()).doesNotContain("Win a prize", "Free money");
        String hash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        assertThat(jdbc.queryForObject("SELECT expires_at FROM user_tokens WHERE token_hash = ?", Timestamp.class, hash)
                .toInstant()).isCloseTo(Instant.now().plus(Duration.ofMinutes(30)), within(Duration.ofMinutes(1)));
    }

    @Test
    void onlyTheNewestEmailWorks() throws Exception {
        String oldToken = tokenFromNewEmail();
        String newToken = tokenFromNewEmail();

        reset(oldToken, "new-password").andExpect(status().isBadRequest());
        reset(newToken, "new-password").andExpect(status().isNoContent());
    }

    /** Someone who clicks twice gets two emails. */
    @RepeatedTest(3)
    void askingTwiceAtOnceLeavesOneLinkThatWorks() throws Exception {
        assertThat(atOnce(() -> requestReset(email).andReturn().getResponse(),
                () -> requestReset(email).andReturn().getResponse()))
                .extracting(MockHttpServletResponse::getStatus).containsExactly(202, 202);
        waitForBackgroundTasks();

        assertThat(emails).hasSize(2);
        assertThat(List.of(reset(token(emails.get(0)), "new-password").andReturn().getResponse().getStatus(),
                reset(token(emails.get(1)), "new-password").andReturn().getResponse().getStatus()))
                .containsExactlyInAnyOrder(204, 400);
    }

    @Test
    void theAddressMustBeValid() throws Exception {
        for (String address : List.of("", "not-an-address", "x".repeat(250) + "@example.com")) {
            requestReset(address).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.email").isNotEmpty());
        }
    }

    /** Or a slow mail server would soon keep every other request, short links included, from the database. */
    @Test
    void noDatabaseConnectionIsHeldWhileTheEmailIsSent() throws Exception {
        CompletableFuture<Integer> held = new CompletableFuture<>();
        doAnswer(call -> held.complete(
                dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections()))
                .when(mailSender).send(any(SimpleMailMessage.class));

        requestReset(email).andExpect(status().isAccepted());

        assertThat(held.get(5, TimeUnit.SECONDS)).isZero();
    }

    // Choosing a new password

    @Test
    void onlyTheNewPasswordWorksAfterwards() throws Exception {
        requestReset(email.toUpperCase()).andExpect(status().isAccepted());
        waitForBackgroundTasks();

        reset(token(emails.get(0)), "new-password").andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(login(email, "password1").getStatus()).isEqualTo(401);
        assertThat(login(email, "new-password").getStatus()).isEqualTo(200);
    }

    /** Whoever knew the old password may be logged in somewhere. */
    @Test
    void everySessionOfTheUserEnds() throws Exception {
        MockHttpServletResponse otherDevice = login(email, "password1");
        String someoneElse = "other-" + email;
        MockHttpServletResponse otherUser = signUp(someoneElse);
        emails.clear();

        reset(tokenFromNewEmail(), "new-password").andExpect(status().isNoContent());

        assertThat(refresh(session).getStatus()).isEqualTo(401);
        assertThat(refresh(otherDevice).getStatus()).isEqualTo(401);
        assertThat(refresh(otherUser).getStatus()).as("another user").isEqualTo(200);
        assertThat(refresh(login(email, "new-password")).getStatus()).as("a new session").isEqualTo(200);
    }

    /** Someone who logs in with the old password at the very same moment must not stay logged in. */
    @RepeatedTest(5)
    void aLoginAtTheSameMomentDoesNotSurvive() throws Exception {
        String token = tokenFromNewEmail();

        List<MockHttpServletResponse> responses = atOnce(
                () -> login(email, "password1"),
                () -> reset(token, "new-password").andReturn().getResponse());

        assertThat(responses.get(1).getStatus()).isEqualTo(204);
        if (responses.get(0).getStatus() == 200) {
            assertThat(refresh(responses.get(0)).getStatus()).isEqualTo(401);
        }
        assertThat(login(email, "new-password").getStatus()).isEqualTo(200);
    }

    /** Anything else that is saved about the user must not bring the old password back. */
    @Test
    void savingSomethingElseKeepsTheNewPassword() {
        UUID userId = userRepository.findByEmail(email).orElseThrow().getId();

        transaction.executeWithoutResult(status -> {
            User user = userRepository.findById(userId).orElseThrow();
            CompletableFuture.runAsync(() -> // on another connection
                    jdbc.update("UPDATE users SET password_hash = 'new' WHERE id = ?", userId)).join();
            user.setVerified(true);
        });

        assertThat(jdbc.queryForMap("SELECT password_hash, is_verified FROM users WHERE id = ?", userId))
                .containsEntry("password_hash", "new").containsEntry("is_verified", true);
    }

    @RepeatedTest(3)
    void aTokenWorksOnlyOnce() throws Exception {
        String token = tokenFromNewEmail();

        assertThat(atOnce(() -> reset(token, "first-password").andReturn().getResponse(),
                () -> reset(token, "second-password").andReturn().getResponse()))
                .extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(204, 410);
        reset(token, "third-password").andExpect(status().isGone())
                .andExpect(jsonPath("$.detail", containsString("already used")));
        assertThat(login(email, "third-password").getStatus()).isEqualTo(401);
    }

    @Test
    void anExpiredTokenNoLongerWorks() throws Exception {
        String token = tokenFromNewEmail();
        expireIn("-1 second");

        reset(token, "new-password").andExpect(status().isGone())
                .andExpect(jsonPath("$.detail", containsString("expired")));

        assertThat(login(email, "password1").getStatus()).isEqualTo(200);
        assertThat(refresh(session).getStatus()).isEqualTo(200);
    }

    @Test
    void aTokenWorksUntilItExpires() throws Exception {
        String token = tokenFromNewEmail();
        expireIn("1 minute");

        reset(token, "new-password").andExpect(status().isNoContent());
    }

    /** The verification link stays valid for a day, so it must not do more than it says. */
    @Test
    void otherTokensDoNotChangeThePassword() throws Exception {
        for (String token : List.of(verificationToken(), "x".repeat(43), "not a token")) {
            reset(token, "new-password").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("not valid")));
        }

        assertThat(login(email, "password1").getStatus()).isEqualTo(200);
    }

    @Test
    void anInvalidPasswordDoesNotUseUpTheToken() throws Exception {
        String token = tokenFromNewEmail();

        for (String password : List.of("", "short12", "x".repeat(129))) {
            reset(token, password).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.password").isNotEmpty());
        }
        mvc.perform(json("/api/v1/auth/password-reset/confirm", "{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.token").isNotEmpty())
                .andExpect(jsonPath("$.errors.password").isNotEmpty());

        reset(token, "new-password").andExpect(status().isNoContent());
    }

    /** They received the email. This is also how someone takes back an address that others signed up with. */
    @Test
    void aResetConfirmsTheEmailAddress() throws Exception {
        reset(tokenFromNewEmail(), "new-password").andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer "
                        + JsonPath.read(login(email, "new-password").getContentAsString(), "$.token")))
                .andExpect(jsonPath("$.user.emailVerified").value(true));
    }

    /** Someone who finds the first email later must not get an error. */
    @Test
    void theVerificationLinkStillWorksAfterwards() throws Exception {
        reset(tokenFromNewEmail(), "new-password").andExpect(status().isNoContent());

        mvc.perform(json("/api/v1/auth/verify-email", "{\"token\":\"" + verificationToken() + "\"}"))
                .andExpect(status().isNoContent());
    }

    private void catchEmails() {
        doAnswer(call -> {
            emails.add(call.getArgument(0));
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
    }

    private MockHttpServletResponse signUp(String address) throws Exception {
        return mvc.perform(json("/api/v1/auth/register", """
                        {"email":"%s","password":"password1","name":"Win a prize","organizationName":"Free money"}"""
                        .formatted(address)))
                .andExpect(status().isCreated()).andReturn().getResponse();
    }

    private ResultActions requestReset(String address) throws Exception {
        return mvc.perform(json("/api/v1/auth/password-reset", "{\"email\":\"" + address + "\"}"));
    }

    private ResultActions reset(String token, String password) throws Exception {
        return mvc.perform(json("/api/v1/auth/password-reset/confirm",
                "{\"token\":\"%s\",\"password\":\"%s\"}".formatted(token, password)));
    }

    private MockHttpServletResponse login(String address, String password) throws Exception {
        return mvc.perform(json("/api/v1/auth/login",
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(address, password))).andReturn().getResponse();
    }

    private MockHttpServletResponse refresh(MockHttpServletResponse loggedIn) throws Exception {
        Cookie cookie = loggedIn.getCookie("refresh_token");
        assertThat(cookie).isNotNull();
        return mvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andReturn().getResponse();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String verificationToken() {
        Matcher link = Pattern.compile("/verify-email/(\\S+)").matcher(verificationEmail);
        assertThat(link.find()).isTrue();
        return link.group(1);
    }

    private String tokenFromNewEmail() throws Exception {
        int before = emails.size();
        requestReset(email).andExpect(status().isAccepted());
        await().atMost(Duration.ofSeconds(10)).until(() -> emails.size() > before);
        return token(emails.get(before));
    }

    private static String token(SimpleMailMessage sent) {
        Matcher link = LINK.matcher(sent.getText());
        assertThat(link.find()).as("a reset link in the email").isTrue();
        return link.group(1);
    }

    private void waitForBackgroundTasks() {
        await().atMost(Duration.ofSeconds(10)).until(() ->
                backgroundTasks.getActiveCount() == 0 && backgroundTasks.getThreadPoolExecutor().getQueue().isEmpty());
    }

    private void expireIn(String interval) {
        assertThat(jdbc.update("UPDATE user_tokens SET expires_at = now() + ?::interval WHERE purpose = 'RESET_PASSWORD'"
                + " AND user_id = (SELECT id FROM users WHERE email = ?)", interval, email)).isEqualTo(1);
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
