package com.linkpulse.tenancy.controller;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestTenant;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Inviting people by email, and joining with the link they receive (ADR-001). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvitationTests {

    private static final Pattern LINK = Pattern.compile("http://localhost:3000/invitations/([A-Za-z0-9_-]{43})\\s");
    private static final String NEW_ACCOUNT = "{\"name\":\"New Person\",\"password\":\"new-password\"}";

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

    private TestTenant admin;
    private UUID workspace;

    @BeforeEach
    void createWorkspaceAndCatchEmails() {
        admin = TestTenant.create(app).colleague(app, WorkspaceRole.ADMIN);
        workspace = admin.workspaceId();
        catchEmails();
    }

    // Inviting

    @Test
    void anInvitationIsSentByEmail() throws Exception {
        jdbc.update("UPDATE organizations SET name = 'Acme' WHERE id = ?", admin.organizationId());
        jdbc.update("UPDATE workspaces SET name = 'Spring sale' WHERE id = ?", workspace);

        String invitation = invite(admin, email, "MEMBER").andExpect(status().isCreated())
                .andExpect(jsonPath("$.keys()", containsInAnyOrder("id", "email", "role", "createdAt", "expiresAt")))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andReturn().getResponse().getContentAsString();

        assertThat(Instant.parse(JsonPath.read(invitation, "$.expiresAt")))
                .isCloseTo(Instant.now().plus(Duration.ofDays(7)), within(Duration.ofMinutes(1)));
        assertThat(emails).singleElement().satisfies(sent -> {
            assertThat(sent.getTo()).containsExactly(email);
            assertThat(sent.getSubject()).contains("Acme");
            assertThat(sent.getText()).contains("Acme", "Spring sale").containsPattern(LINK);
        });
    }

    /** Whoever can read the API's answers or the database must not be able to join in someone's place. */
    @Test
    void onlyTheEmailContainsTheToken() throws Exception {
        String created = invite(admin, email, "MEMBER").andReturn().getResponse().getContentAsString();
        String token = tokenFromLastEmail();
        String listed = list(admin).andReturn().getResponse().getContentAsString();

        String hash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        assertThat(created + listed).doesNotContain(token, hash);
        assertThat(jdbc.queryForList("SELECT token_hash FROM invitations WHERE email = ?", String.class, email))
                .containsExactly(hash);
    }

    @Test
    void onlyAdminsManageInvitations() throws Exception {
        TestTenant viewer = admin.colleague(app, WorkspaceRole.VIEWER);
        TestTenant member = admin.colleague(app, WorkspaceRole.MEMBER);
        UUID invitation = idOf(invite(admin, email, "MEMBER"));

        for (TestTenant caller : List.of(viewer, member)) {
            for (ResultActions refused : List.of(invite(caller, "other@example.com", "VIEWER"), list(caller),
                    revoke(caller, invitation))) {
                refused.andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.detail").value("You don't have permission to do this."));
            }
        }
        assertThat(emails).hasSize(1);

        for (String orgRole : List.of("ADMIN", "OWNER")) {
            TestTenant orgAdmin = colleagueWithOrgRole(orgRole);
            UUID theirs = idOf(invite(orgAdmin, UUID.randomUUID() + "@example.com", "ADMIN"));
            list(orgAdmin).andExpect(status().isOk());
            revoke(orgAdmin, theirs).andExpect(status().isNoContent());
        }
    }

    @Test
    void whoeverCanAlreadyUseTheWorkspaceIsNotInvited() throws Exception {
        TestTenant member = admin.colleague(app, WorkspaceRole.VIEWER);
        TestTenant ownerWithoutMembership = colleagueWithOrgRole("OWNER");
        jdbc.update("DELETE FROM memberships WHERE user_id = ?", ownerWithoutMembership.userId());

        for (String address : List.of(emailOf(member), emailOf(member).toUpperCase(), emailOf(ownerWithoutMembership))) {
            invite(admin, address, "ADMIN").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail", containsString("already")));
        }
        assertThat(emails).isEmpty();
    }

    /** Whether someone has an account elsewhere is none of the inviter's business. */
    @Test
    void theAnswerDoesNotTellWhetherSomeoneHasAnAccount() throws Exception {
        String known = emailOf(TestTenant.create(app));

        invite(admin, known, "MEMBER").andExpect(status().isCreated())
                .andExpect(jsonPath("$.keys()", containsInAnyOrder("id", "email", "role", "createdAt", "expiresAt")));
        invite(admin, email, "MEMBER").andExpect(status().isCreated());

        assertThat(emails.get(0).getText().replaceAll(LINK.pattern(), "LINK"))
                .isEqualTo(emails.get(1).getText().replaceAll(LINK.pattern(), "LINK"));
    }

    @Test
    void invitingSomeoneAgainReplacesTheirInvitation() throws Exception {
        invite(admin, email, "ADMIN");
        String oldToken = tokenFromLastEmail();

        invite(admin, email.toUpperCase(), "VIEWER").andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email));

        list(admin).andExpect(jsonPath("$[*].role", contains("VIEWER")));
        accept(oldToken, null, NEW_ACCOUNT).andExpect(status().isNotFound());
        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace.role").value("VIEWER"));
    }

    @RepeatedTest(3)
    void invitingSomeoneTwiceAtOnceLeavesOneInvitation() throws Exception {
        assertThat(atOnce(() -> invite(admin, email, "MEMBER"))).contains(201).isSubsetOf(201, 409);

        list(admin).andExpect(jsonPath("$[*].email", contains(email)));
    }

    @Test
    void theAddressAndRoleMustBeValid() throws Exception {
        for (String address : List.of("", "not-an-address", "a@example.com, b@example.com", "x".repeat(250) + "@example.com")) {
            invite(admin, address, "MEMBER").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.email").isNotEmpty());
        }
        mvc.perform(json(post(invitations(workspace)), "{}").with(admin)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.keys()", containsInAnyOrder("email", "role")));
        // A role in the organization is not for a workspace's admins to give.
        invite(admin, email, "OWNER").andExpect(status().isBadRequest());
        assertThat(emails).isEmpty();
    }

    @Test
    void afterAFailedEmailTheAdminCanTryAgain() throws Exception {
        doThrow(new MailSendException("down")).when(mailSender).send(any(SimpleMailMessage.class));
        invite(admin, email, "MEMBER").andExpect(status().isServiceUnavailable());

        catchEmails();
        invite(admin, email, "MEMBER").andExpect(status().isCreated());
        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isOk());
    }

    /** Or a slow mail server would soon keep every other request, short links included, from the database. */
    @Test
    void noDatabaseConnectionIsHeldWhileTheEmailIsSent() throws Exception {
        AtomicInteger held = new AtomicInteger(-1);
        doAnswer(call -> {
            held.set(dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections());
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        invite(admin, email, "MEMBER").andExpect(status().isCreated());

        assertThat(held).hasValue(0);
    }

    // Listing and revoking

    @Test
    void theListShowsThisWorkspacesOpenInvitationsNewestFirst() throws Exception {
        invite(admin, "first-" + email, "MEMBER");
        invite(admin, "second-" + email, "VIEWER");
        invite(admin, "joined-" + email, "VIEWER");
        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isOk());
        TestTenant elsewhere = TestTenant.create(app).colleague(app, WorkspaceRole.ADMIN);
        invite(elsewhere, "elsewhere-" + email, "VIEWER");
        expire("first-" + email); // still listed, so that an admin sees who never joined

        list(admin).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].email", contains("second-" + email, "first-" + email)));
    }

    @Test
    void aRevokedInvitationNoLongerWorks() throws Exception {
        UUID invitation = idOf(invite(admin, email, "MEMBER"));

        revoke(admin, invitation).andExpect(status().isNoContent());

        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isNotFound());
        list(admin).andExpect(jsonPath("$").isEmpty());
        revoke(admin, invitation).andExpect(status().isNotFound());
        assertThat(usersWith(email)).isZero();
    }

    @Test
    void onlyThisWorkspacesOpenInvitationsCanBeRevoked() throws Exception {
        UUID open = idOf(invite(admin, email, "MEMBER"));
        String token = tokenFromLastEmail();
        TestTenant stranger = TestTenant.create(app).colleague(app, WorkspaceRole.ADMIN);

        revoke(stranger, open).andExpect(status().isNotFound());
        accept(token, null, NEW_ACCOUNT).andExpect(status().isOk());

        revoke(admin, open).andExpect(status().isNotFound());
        accept(token, null, NEW_ACCOUNT).andExpect(status().isGone());
    }

    // Accepting

    @Test
    void someoneNewGetsAnAccountAndIsLoggedIn() throws Exception {
        invite(admin, email.toUpperCase(), "VIEWER");

        String joined = accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace.id").value(workspace.toString()))
                .andExpect(jsonPath("$.workspace.role").value("VIEWER"))
                .andExpect(jsonPath("$.session.email").value(email))
                .andExpect(jsonPath("$.session.organizationId").value(admin.organizationId().toString()))
                .andExpect(cookie().httpOnly("refresh_token", true))
                .andExpect(cookie().secure("refresh_token", true))
                .andExpect(cookie().path("refresh_token", "/api/v1/auth"))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + JsonPath.read(joined, "$.session.token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.name").value("New Person"))
                .andExpect(jsonPath("$.organization.role").value("MEMBER"))
                .andExpect(jsonPath("$.workspaces[*].id", contains(workspace.toString())))
                .andExpect(jsonPath("$.workspaces[*].role", contains("VIEWER")));
        mvc.perform(json(post("/api/v1/auth/login"),
                "{\"email\":\"%s\",\"password\":\"new-password\"}".formatted(email))).andExpect(status().isOk());
    }

    /** ADR-001: one account can belong to several organizations. */
    @Test
    void someoneFromAnotherOrganizationJoinsWithTheirAccount() throws Exception {
        TestTenant guest = TestTenant.create(app);
        invite(admin, emailOf(guest), "ADMIN");

        accept(tokenFromLastEmail(), guest, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace.id").value(workspace.toString()))
                .andExpect(jsonPath("$.session").doesNotExist())
                .andExpect(cookie().doesNotExist("refresh_token"));

        list(guest.in(workspace)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/me").with(guest))
                .andExpect(jsonPath("$.organization.id").value(guest.organizationId().toString()))
                .andExpect(jsonPath("$.workspaces[*].id",
                        containsInAnyOrder(guest.workspaceId().toString(), workspace.toString())));
        assertThat(orgRoles(admin.organizationId(), guest)).containsExactly("MEMBER");
    }

    @Test
    void aColleagueJoinsAnotherWorkspaceAndKeepsTheirOtherRoles() throws Exception {
        TestTenant colleague = admin.colleague(app, WorkspaceRole.MEMBER);
        UUID clients = jdbc.queryForObject("INSERT INTO workspaces (organization_id, name, slug)"
                + " VALUES (?, 'Clients', 'clients') RETURNING id", UUID.class, admin.organizationId());
        invite(colleagueWithOrgRole("OWNER").in(clients), emailOf(colleague), "VIEWER");

        accept(tokenFromLastEmail(), colleague, null).andExpect(status().isOk());

        mvc.perform(get("/api/v1/me").with(colleague))
                .andExpect(jsonPath("$.workspaces[*].name", contains("Clients", "Default")))
                .andExpect(jsonPath("$.workspaces[*].role", contains("VIEWER", "MEMBER")));
        assertThat(orgRoles(admin.organizationId(), colleague)).containsExactly("MEMBER");
    }

    /** Someone who got hold of the email must not be able to set a new password for the account. */
    @Test
    void whoeverHasAnAccountMustLogInToAccept() throws Exception {
        TestTenant guest = TestTenant.create(app);
        invite(admin, emailOf(guest), "MEMBER");
        String token = tokenFromLastEmail();

        for (String body : new String[]{NEW_ACCOUNT, null}) {
            accept(token, null, body).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail", containsString("Log in")));
        }

        assertThat(orgRoles(admin.organizationId(), guest)).isEmpty();
        mvc.perform(json(post("/api/v1/auth/login"),
                        "{\"email\":\"%s\",\"password\":\"password1\"}".formatted(emailOf(guest))))
                .andExpect(status().isOk());
        accept(token, guest, null).andExpect(status().isOk());
    }

    @Test
    void nobodyElseCanAcceptAnInvitation() throws Exception {
        TestTenant someoneElse = TestTenant.create(app);
        TestTenant guest = TestTenant.create(app);
        for (String invited : List.of(email, emailOf(guest))) {
            invite(admin, invited, "ADMIN");

            for (String body : new String[]{null, NEW_ACCOUNT}) {
                accept(tokenFromLastEmail(), someoneElse, body).andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.detail", containsString("another email address")));
            }
        }

        assertThat(orgRoles(admin.organizationId(), someoneElse)).isEmpty();
        assertThat(usersWith(email)).isZero();
        list(admin).andExpect(jsonPath("$.length()").value(2));
        accept(tokenFromLastEmail(), guest, null).andExpect(status().isOk());
    }

    @RepeatedTest(3)
    void anInvitationWorksOnlyOnce() throws Exception {
        invite(admin, email, "MEMBER");
        String token = tokenFromLastEmail();

        assertThat(atOnce(() -> accept(token, null, NEW_ACCOUNT))).containsExactlyInAnyOrder(200, 410);
        assertThat(usersWith(email)).isEqualTo(1);
    }

    @Test
    void anExpiredInvitationNoLongerWorks() throws Exception {
        invite(admin, email, "MEMBER");
        expire(email);

        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isGone())
                .andExpect(jsonPath("$.detail", containsString("expired")));
        assertThat(usersWith(email)).isZero();

        TestTenant guest = TestTenant.create(app);
        invite(admin, emailOf(guest), "MEMBER");
        expire(emailOf(guest));
        accept(tokenFromLastEmail(), guest, null).andExpect(status().isGone());
        assertThat(orgRoles(admin.organizationId(), guest)).isEmpty();
    }

    @Test
    void anInvitationWorksUntilItExpires() throws Exception {
        invite(admin, email, "MEMBER");
        jdbc.update("UPDATE invitations SET expires_at = now() + interval '1 minute' WHERE email = ?", email);

        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isOk());
    }

    @Test
    void anExpiredInvitationCanBeSentAgain() throws Exception {
        invite(admin, email, "MEMBER");
        String oldToken = tokenFromLastEmail();
        expire(email);

        invite(admin, email, "MEMBER").andExpect(status().isCreated());

        list(admin).andExpect(jsonPath("$[*].email", contains(email)));
        accept(oldToken, null, NEW_ACCOUNT).andExpect(status().isNotFound());
        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isOk());
    }

    /** Someone who was removed can't let themselves in again with the email they still have. */
    @Test
    void whoeverWasRemovedNeedsANewInvitation() throws Exception {
        TestTenant guest = TestTenant.create(app);
        invite(admin, emailOf(guest), "ADMIN");
        String oldToken = tokenFromLastEmail();
        accept(oldToken, guest, null).andExpect(status().isOk());

        remove(guest).andExpect(status().isNoContent());
        accept(oldToken, guest, null).andExpect(status().isGone());
        links(guest).andExpect(status().isForbidden());

        invite(admin, emailOf(guest), "VIEWER").andExpect(status().isCreated());
        accept(tokenFromLastEmail(), guest, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace.role").value("VIEWER"));
        links(guest).andExpect(status().isOk());
        list(guest.in(workspace)).andExpect(status().isForbidden()); // no longer an admin
        assertThat(orgRoles(admin.organizationId(), guest)).containsExactly("MEMBER");
    }

    /** The workspace must not end up without an admin if the invitation is never accepted. */
    @Test
    void theLastAdminCanLeaveOnceAnInvitedAdminHasJoined() throws Exception {
        invite(admin, email, "ADMIN");
        remove(admin).andExpect(status().isConflict());

        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isOk());
        remove(admin).andExpect(status().isNoContent());
    }

    /** Whoever comes first wins, and the other is told so. */
    @RepeatedTest(5)
    void anInvitationIsEitherRevokedOrAccepted() throws Exception {
        UUID invitation = idOf(invite(admin, email, "MEMBER"));
        String token = tokenFromLastEmail();

        List<Integer> statuses = atOnce(() -> revoke(admin, invitation), () -> accept(token, null, NEW_ACCOUNT));

        assertThat(statuses).as("revoke, accept").isIn(List.of(204, 404), List.of(404, 200));
        assertThat(usersWith(email)).isEqualTo(statuses.get(1) == 200 ? 1 : 0);
    }

    /** Neither request sees the account that the other one is creating. */
    @RepeatedTest(3)
    void acceptingTwoInvitationsAtOnceCreatesOneAccount() throws Exception {
        invite(admin, email, "MEMBER");
        String here = tokenFromLastEmail();
        invite(TestTenant.create(app).colleague(app, WorkspaceRole.ADMIN), email, "MEMBER");
        String elsewhere = tokenFromLastEmail();

        List<Integer> statuses = atOnce(() -> accept(here, null, NEW_ACCOUNT), () -> accept(elsewhere, null, NEW_ACCOUNT));

        assertThat(statuses).containsOnlyOnce(200).containsAnyOf(401, 409);
        assertThat(usersWith(email)).isEqualTo(1);
        // The other invitation is still open for the new account.
        String session = mvc.perform(json(post("/api/v1/auth/login"),
                        "{\"email\":\"%s\",\"password\":\"new-password\"}".formatted(email)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/invitations/{token}/accept", statuses.get(0) == 200 ? elsewhere : here)
                .header("Authorization", "Bearer " + JsonPath.read(session, "$.token"))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"workspaces", "organizations"})
    void nobodyJoinsWhatWasDeleted(String table) throws Exception {
        invite(admin, email, "MEMBER");
        jdbc.update("UPDATE " + table + " SET deleted_at = now() WHERE id = ?",
                table.equals("workspaces") ? workspace : admin.organizationId());

        accept(tokenFromLastEmail(), null, NEW_ACCOUNT).andExpect(status().isNotFound());
        assertThat(usersWith(email)).isZero();
    }

    @Test
    void aNewAccountNeedsANameAndAPassword() throws Exception {
        invite(admin, email, "MEMBER");
        String token = tokenFromLastEmail();

        accept(token, null, null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("password")));
        accept(token, null, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.keys()", containsInAnyOrder("name", "password")));
        accept(token, null, "{\"name\":\"New Person\",\"password\":\"short\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").isNotEmpty());

        assertThat(usersWith(email)).isZero();
        accept(token, null, NEW_ACCOUNT).andExpect(status().isOk());
    }

    /** The email and role come from the invitation, whatever else the request contains. */
    @Test
    void nothingElseCanBeChosen() throws Exception {
        invite(admin, email, "VIEWER");

        accept(tokenFromLastEmail(), null, """
                {"name":"New Person","password":"new-password","email":"boss@example.com","role":"ADMIN",
                 "workspaceId":"%s","organizationId":"%s"}""".formatted(UUID.randomUUID(), UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.email").value(email))
                .andExpect(jsonPath("$.workspace.id").value(workspace.toString()))
                .andExpect(jsonPath("$.workspace.role").value("VIEWER"));
    }

    private void catchEmails() {
        doAnswer(call -> {
            emails.add(call.getArgument(0));
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
    }

    private ResultActions invite(TestTenant caller, String address, String role) throws Exception {
        return mvc.perform(json(post(invitations(caller.workspaceId())),
                "{\"email\":\"%s\",\"role\":\"%s\"}".formatted(address, role)).with(caller));
    }

    private ResultActions list(TestTenant caller) throws Exception {
        return mvc.perform(get(invitations(caller.workspaceId())).with(caller));
    }

    private ResultActions revoke(TestTenant caller, UUID invitation) throws Exception {
        return mvc.perform(delete(invitations(caller.workspaceId()) + "/" + invitation).with(caller));
    }

    private ResultActions remove(TestTenant member) throws Exception {
        return mvc.perform(delete("/api/v1/workspaces/{id}/members/{userId}", workspace, member.userId()).with(admin));
    }

    private ResultActions links(TestTenant caller) throws Exception {
        return mvc.perform(get("/api/v1/links").with(caller.in(workspace)));
    }

    /** @param caller null for someone who is not logged in */
    private ResultActions accept(String token, TestTenant caller, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/v1/invitations/{token}/accept", token);
        if (body != null) {
            json(request, body);
        }
        return mvc.perform(caller == null ? request : request.with(caller));
    }

    private static String invitations(UUID workspaceId) {
        return "/api/v1/workspaces/" + workspaceId + "/invitations";
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String tokenFromLastEmail() {
        Matcher link = LINK.matcher(emails.get(emails.size() - 1).getText());
        assertThat(link.find()).as("an invitation link in the email").isTrue();
        return link.group(1);
    }

    private static UUID idOf(ResultActions created) throws Exception {
        return UUID.fromString(JsonPath.read(created.andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id"));
    }

    /** The statuses of the same request, sent twice at the same moment. */
    private static List<Integer> atOnce(Callable<ResultActions> request) throws Exception {
        return atOnce(request, request);
    }

    private static List<Integer> atOnce(Callable<ResultActions> first, Callable<ResultActions> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = Stream.of(first, second).map(request -> threads.submit(() -> {
                start.await();
                return request.call().andReturn().getResponse().getStatus();
            })).toList();
            return List.of(results.get(0).get(), results.get(1).get());
        }
    }

    private TestTenant colleagueWithOrgRole(String role) {
        TestTenant colleague = admin.colleague(app, WorkspaceRole.VIEWER);
        jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", role, colleague.userId());
        return colleague;
    }

    private void expire(String address) {
        assertThat(jdbc.update("UPDATE invitations SET expires_at = now() - interval '1 second' WHERE email = ?",
                address)).isEqualTo(1);
    }

    private String emailOf(TestTenant user) {
        return jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, user.userId());
    }

    private int usersWith(String address) {
        return jdbc.queryForObject("SELECT count(*) FROM users WHERE lower(email) = ?", Integer.class, address);
    }

    private List<String> orgRoles(UUID organizationId, TestTenant user) {
        return jdbc.queryForList("SELECT role FROM org_members WHERE organization_id = ? AND user_id = ?",
                String.class, organizationId, user.userId());
    }
}
