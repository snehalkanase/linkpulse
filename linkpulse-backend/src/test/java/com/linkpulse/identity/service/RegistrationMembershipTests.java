package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Signing up creates your own organization. Joining someone else's needs an invitation (ADR-001). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RegistrationMembershipTests {

    /** Signing up sends an email. */
    @MockitoBean
    private MailSender mailSender;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = UUID.randomUUID() + "@example.com";
    private final String organizationName = "Acme " + UUID.randomUUID();

    /** Nothing else the client sends matters (BUG-03, BUG-05). */
    @ParameterizedTest(name = "extra JSON: [{0}]")
    @ValueSource(strings = {"", ",\"role\":\"USER\"", ",\"planType\":\"ENTERPRISE\"",
            ",\"organizationId\":\"00000000-0000-0000-0000-000000000001\""})
    void signingUpCreatesAnOrganizationThatTheUserOwns(String extraJson) throws Exception {
        String response = signUp(email, extraJson).andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizationName").value(organizationName))
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(JsonPath.read(response, "$.userId"));
        UUID orgId = UUID.fromString(JsonPath.read(response, "$.organizationId"));

        assertThat(jdbc.queryForMap("SELECT name, plan_type, deleted_at FROM organizations WHERE id = ?", orgId))
                .containsEntry("name", organizationName)
                .containsEntry("plan_type", "FREE")
                .containsEntry("deleted_at", null);
        assertThat(jdbc.queryForList("SELECT organization_id || ' ' || role FROM org_members WHERE user_id = ?",
                String.class, userId)).containsExactly(orgId + " OWNER");
        assertThat(jdbc.queryForList("""
                SELECT w.name || ' ' || w.slug || ' ' || m.role
                  FROM workspaces w LEFT JOIN memberships m ON m.workspace_id = w.id AND m.user_id = ?
                 WHERE w.organization_id = ?""", String.class, userId, orgId))
                .containsExactly("Default default ADMIN");
    }

    @Test
    void theSameNameGivesASeparateOrganization() throws Exception {
        signUp(email, "").andExpect(status().isCreated());
        signUp("other-" + email, "").andExpect(status().isCreated());

        assertThat(organizationsWithThisName()).isEqualTo(2);
    }

    @Test
    void aRefusedSignUpLeavesNoOrganizationBehind() throws Exception {
        signUp(email, "").andExpect(status().isCreated());
        signUp(email, "").andExpect(status().isConflict());
        signUp(email.toUpperCase(), "").andExpect(status().isConflict());

        assertThat(organizationsWithThisName()).isEqualTo(1);
    }

    /** Anyone who knew or guessed a code could join. */
    @Test
    void anOrganizationCodeNoLongerLetsAnyoneJoin() throws Exception {
        String code = "OLD" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID orgId = jdbc.queryForObject("INSERT INTO organizations (name, code) VALUES ('Old', ?) RETURNING id",
                UUID.class, code);
        jdbc.update("INSERT INTO workspaces (organization_id, name, slug) VALUES (?, 'Default', 'default')", orgId);

        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","password":"password1","name":"New","organizationCode":"%s"}"""
                        .formatted(email, code)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.organizationName").isNotEmpty());
        signUp(email, ",\"organizationCode\":\"" + code + "\"").andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM org_members WHERE organization_id = ?",
                Long.class, orgId)).isZero();
    }

    private ResultActions signUp(String email, String extraJson) throws Exception {
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"password1","name":"New","organizationName":"%s"%s}"""
                .formatted(email, organizationName, extraJson)));
    }

    private Long organizationsWithThisName() {
        return jdbc.queryForObject("SELECT count(*) FROM organizations WHERE name = ?", Long.class, organizationName);
    }
}
