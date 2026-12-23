package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** V5 covers users who already existed; new ones get the same kind of rows when they register. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RegistrationMembershipTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    /** BUG-03: the client could choose its own role. Now nothing it sends in "role" matters. */
    @ParameterizedTest(name = "extra JSON: [{0}]")
    @ValueSource(strings = {"", ",\"role\":\"ADMIN\"", ",\"role\":\"OWNER\"", ",\"role\":null"})
    void everyoneWhoJoinsWithACodeIsAPlainMember(String extraJson) throws Exception {
        Organization org = new Organization();
        org.setName("Join me");
        org.setCode("RM" + UUID.randomUUID().toString().substring(0, 8));
        organizationService.createOrganization(org);

        String response = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s@example.com","password":"password1","name":"New",
                                 "organizationCode":"%s"%s}""".formatted(UUID.randomUUID(), org.getCode(), extraJson)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"))
                .andReturn().getResponse().getContentAsString();

        UUID userId = UUID.fromString(JsonPath.read(response, "$.userId"));
        assertThat(jdbc.queryForList("SELECT role FROM users WHERE id = ?", String.class, userId))
                .containsExactly("USER");
        assertThat(jdbc.queryForList("SELECT role FROM org_members WHERE user_id = ? AND organization_id = ?",
                String.class, userId, org.getId())).containsExactly("MEMBER");
        assertThat(jdbc.queryForList("""
                SELECT m.role FROM memberships m JOIN workspaces w ON w.id = m.workspace_id
                 WHERE m.user_id = ? AND w.organization_id = ? AND w.slug = 'default'""",
                String.class, userId, org.getId())).containsExactly("MEMBER");
    }
}
