package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestTenant;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A new account can't create links until its email address is confirmed (ADR-002). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EmailVerificationTests {

    private static final Pattern LINK = Pattern.compile("http://localhost:3000/verify-email/([A-Za-z0-9_-]{43})\\s");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext app;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @MockitoBean
    private MailSender mailSender;

    private final List<SimpleMailMessage> emails = new CopyOnWriteArrayList<>();
    private final String email = UUID.randomUUID() + "@example.com";

    @BeforeEach
    void catchEmails() {
        doAnswer(call -> {
            emails.add(call.getArgument(0));
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void aNewAccountIsNotVerifiedAndGetsAnEmail() throws Exception {
        String session = signUp(email.toUpperCase());

        me(session).andExpect(jsonPath("$.user.emailVerified").value(false));
        assertThat(emails).singleElement().satisfies(sent -> {
            assertThat(sent.getTo()).containsExactly(email);
            assertThat(sent.getText()).containsPattern(LINK);
        });
        assertThat(jdbc.queryForObject("SELECT t.expires_at FROM user_tokens t JOIN users u ON u.id = t.user_id"
                + " WHERE u.email = ?", java.sql.Timestamp.class, email).toInstant())
                .isCloseTo(Instant.now().plus(Duration.ofHours(24)), within(Duration.ofMinutes(1)));
    }

    /** The same address in capitals is the same address. */
    @Test
    void signingUpAgainWithTheSameAddressChangesNothing() throws Exception {
        signUp(email);

        for (String same : List.of(email, email.toUpperCase())) {
            register(same).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail", containsString("already exists")));
        }

        assertThat(emails).as("only the first one").hasSize(1);
        verify(tokenFromLastEmail()).andExpect(status().isNoContent());
    }

    /** Anyone can sign up with someone else's address, and must not get a message of their own delivered there. */
    @Test
    void theEmailContainsNothingTheUserTyped() throws Exception {
        signUp(email);

        assertThat(emails).singleElement().satisfies(sent ->
                assertThat(sent.getSubject() + sent.getText()).doesNotContain("Win a prize", "Free money"));
    }

    /** Whoever can read the API's answers or the database must not be able to confirm an address. */
    @Test
    void onlyTheEmailContainsTheToken() throws Exception {
        String session = signUp(email);
        String token = tokenFromLastEmail();

        String hash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        assertThat(session).doesNotContain(token, hash);
        assertThat(jdbc.queryForList("SELECT t.token_hash FROM user_tokens t JOIN users u ON u.id = t.user_id"
                + " WHERE u.email = ?", String.class, email)).containsExactly(hash);
    }

    /** The access token stays the same: whether the address is confirmed is looked up each time. */
    @Test
    void linksCanBeCreatedOnceTheAddressIsConfirmed() throws Exception {
        String session = signUp(email);

        createLink(session).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("Confirm your email address")));
        mvc.perform(get("/api/v1/links").header("Authorization", bearer(session))
                .header("X-Workspace-Id", workspaceOf(session))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM links l JOIN users u ON u.id = l.created_by"
                + " WHERE u.email = ?", Integer.class, email)).isZero();

        verify(tokenFromLastEmail()).andExpect(status().isNoContent());

        me(session).andExpect(jsonPath("$.user.emailVerified").value(true));
        createLink(session).andExpect(status().isCreated());
    }

    /** Short codes are shared by everyone, so this would tell something about other people's links. */
    @Test
    void someoneUnverifiedIsNotToldWhetherAnAliasIsTaken() throws Exception {
        TestTenant other = TestTenant.create(app);
        String alias = "taken-" + UUID.randomUUID().toString().substring(0, 8);
        String body = "{\"originalUrl\":\"https://example.com\",\"customAlias\":\"" + alias + "\"}";
        mvc.perform(json(post("/api/v1/links"), body).with(other)).andExpect(status().isCreated());
        String session = signUp(email);

        mvc.perform(json(post("/api/v1/links"), body).header("Authorization", bearer(session))
                .header("X-Workspace-Id", workspaceOf(session))).andExpect(status().isForbidden());
    }

    @RepeatedTest(3)
    void aTokenWorksOnlyOnce() throws Exception {
        signUp(email);
        String token = tokenFromLastEmail();

        assertThat(atOnce(() -> verify(token))).containsExactlyInAnyOrder(204, 410);
        verify(token).andExpect(status().isGone()).andExpect(jsonPath("$.detail", containsString("already used")));
    }

    @Test
    void anExpiredTokenNoLongerWorks() throws Exception {
        String session = signUp(email);
        expireIn("-1 second");

        verify(tokenFromLastEmail()).andExpect(status().isGone())
                .andExpect(jsonPath("$.detail", containsString("expired")));
        me(session).andExpect(jsonPath("$.user.emailVerified").value(false));

        sendAgain(session).andExpect(status().isNoContent());
        verify(tokenFromLastEmail()).andExpect(status().isNoContent());
    }

    @Test
    void aTokenWorksUntilItExpires() throws Exception {
        signUp(email);
        expireIn("1 minute");

        verify(tokenFromLastEmail()).andExpect(status().isNoContent());
    }

    @Test
    void invalidTokensAreRejected() throws Exception {
        String session = signUp(email);

        for (String unknown : List.of("x".repeat(43), "not a token")) {
            verify(unknown).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("not valid")));
        }
        verify("").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.token").isNotEmpty());
        mvc.perform(json(post("/api/v1/auth/verify-email"), "{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.token").isNotEmpty());
        me(session).andExpect(jsonPath("$.user.emailVerified").value(false));
    }

    @Test
    void aTokenForSomethingElseDoesNotConfirmTheAddress() throws Exception {
        String session = signUp(email);
        assertThat(jdbc.update("UPDATE user_tokens SET purpose = 'RESET_PASSWORD' WHERE user_id ="
                + " (SELECT id FROM users WHERE email = ?)", email)).isEqualTo(1);

        verify(tokenFromLastEmail()).andExpect(status().isBadRequest());
        me(session).andExpect(jsonPath("$.user.emailVerified").value(false));
    }

    // Sending the email again

    @Test
    void onlyTheNewestEmailWorks() throws Exception {
        String session = signUp(email);
        String oldToken = tokenFromLastEmail();

        sendAgain(session).andExpect(status().isNoContent());

        assertThat(emails).hasSize(2);
        assertThat(emails.get(1).getTo()).containsExactly(email);
        verify(oldToken).andExpect(status().isBadRequest());
        verify(tokenFromLastEmail()).andExpect(status().isNoContent());
    }

    @RepeatedTest(3)
    void sendingItTwiceAtOnceLeavesOneTokenThatWorks() throws Exception {
        String session = signUp(email);

        assertThat(atOnce(() -> sendAgain(session))).containsExactly(204, 204);

        assertThat(List.of(verify(token(emails.get(1))).andReturn().getResponse().getStatus(),
                verify(token(emails.get(2))).andReturn().getResponse().getStatus()))
                .containsExactlyInAnyOrder(204, 400);
    }

    @Test
    void onlySomeoneUnverifiedGetsAnotherEmail() throws Exception {
        mvc.perform(post("/api/v1/me/verification-email")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/me/verification-email").with(TestTenant.create(app)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("already")));

        assertThat(emails).isEmpty();
    }

    // When the email can't be sent

    @Test
    void aFailedEmailDoesNotUndoTheSignUp() throws Exception {
        doThrow(new MailSendException("down")).when(mailSender).send(any(SimpleMailMessage.class));
        String session = signUp(email);
        sendAgain(session).andExpect(status().isServiceUnavailable());

        catchEmails();
        sendAgain(session).andExpect(status().isNoContent());
        verify(tokenFromLastEmail()).andExpect(status().isNoContent());
    }

    /** Or a slow mail server would soon keep every other request, short links included, from the database. */
    @Test
    void noDatabaseConnectionIsHeldWhileTheEmailIsSent() throws Exception {
        AtomicInteger held = new AtomicInteger(-1);
        doAnswer(call -> {
            held.set(dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections());
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        String session = signUp(email);
        assertThat(held).hasValue(0);

        held.set(-1);
        sendAgain(session).andExpect(status().isNoContent());
        assertThat(held).hasValue(0);
    }

    // Invitations are sent to the address too, so whoever has the link reads its email.

    @Test
    void anAccountCreatedWithAnInvitationIsVerified() throws Exception {
        String invitation = invite(email);

        String joined = mvc.perform(json(post("/api/v1/invitations/{token}/accept", invitation),
                        "{\"name\":\"New Person\",\"password\":\"password1\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + JsonPath.read(joined, "$.session.token")))
                .andExpect(jsonPath("$.user.emailVerified").value(true));
        assertThat(emails).as("only the invitation").hasSize(1);
    }

    @Test
    void acceptingAnInvitationConfirmsTheAddressOfAnExistingAccount() throws Exception {
        String session = signUp(email);

        mvc.perform(post("/api/v1/invitations/{token}/accept", invite(email)).header("Authorization", bearer(session)))
                .andExpect(status().isOk());

        me(session).andExpect(jsonPath("$.user.emailVerified").value(true));
    }

    /** @return the answer to the sign-up */
    private String signUp(String address) throws Exception {
        return register(address).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private ResultActions register(String address) throws Exception {
        return mvc.perform(json(post("/api/v1/auth/register"), """
                {"email":"%s","password":"password1","name":"Win a prize","organizationName":"Free money"}"""
                .formatted(address)));
    }

    private ResultActions verify(String token) throws Exception {
        return mvc.perform(json(post("/api/v1/auth/verify-email"), "{\"token\":\"" + token + "\"}"));
    }

    private ResultActions sendAgain(String session) throws Exception {
        return mvc.perform(post("/api/v1/me/verification-email").header("Authorization", bearer(session)));
    }

    private ResultActions me(String session) throws Exception {
        return mvc.perform(get("/api/v1/me").header("Authorization", bearer(session))).andExpect(status().isOk());
    }

    private ResultActions createLink(String session) throws Exception {
        return mvc.perform(json(post("/api/v1/links"), "{\"originalUrl\":\"https://example.com\"}")
                .header("Authorization", bearer(session)).header("X-Workspace-Id", workspaceOf(session)));
    }

    /** @return the token from the email */
    private String invite(String address) throws Exception {
        TestTenant admin = TestTenant.create(app).colleague(app, WorkspaceRole.ADMIN);
        mvc.perform(json(post("/api/v1/workspaces/{id}/invitations", admin.workspaceId()),
                "{\"email\":\"%s\",\"role\":\"MEMBER\"}".formatted(address)).with(admin)).andExpect(status().isCreated());
        Matcher link = Pattern.compile("/invitations/(\\S+)").matcher(emails.get(emails.size() - 1).getText());
        assertThat(link.find()).isTrue();
        return link.group(1);
    }

    private static String bearer(String session) {
        return "Bearer " + JsonPath.read(session, "$.token");
    }

    private UUID workspaceOf(String session) {
        return jdbc.queryForObject("SELECT id FROM workspaces WHERE organization_id = ?", UUID.class,
                UUID.fromString(JsonPath.read(session, "$.organizationId")));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private void expireIn(String interval) {
        assertThat(jdbc.update("UPDATE user_tokens SET expires_at = now() + ?::interval WHERE user_id ="
                + " (SELECT id FROM users WHERE email = ?)", interval, email)).isEqualTo(1);
    }

    private String tokenFromLastEmail() {
        return token(emails.get(emails.size() - 1));
    }

    private static String token(SimpleMailMessage sent) {
        Matcher link = LINK.matcher(sent.getText());
        assertThat(link.find()).as("a verification link in the email").isTrue();
        return link.group(1);
    }

    /** The statuses of the same request, sent twice at the same moment. */
    private static List<Integer> atOnce(Callable<ResultActions> request) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Integer> send = () -> {
            start.await();
            return request.call().andReturn().getResponse().getStatus();
        };
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = List.of(threads.submit(send), threads.submit(send));
            return List.of(results.get(0).get(), results.get(1).get());
        }
    }
}
