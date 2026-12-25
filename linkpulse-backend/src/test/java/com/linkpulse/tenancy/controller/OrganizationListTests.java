package com.linkpulse.tenancy.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.identity.entity.Role;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Organization used to serialise its users, links and domains, and each of those pointed back
 * to the organization, so the response nested itself until Jackson gave up (invalid JSON).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@WithMockUser
class OrganizationListTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper json;

    @Test
    void organizationWithMembersIsListedAsValidJsonWithoutItsCollections() throws Exception {
        Organization org = new Organization();
        org.setName("With member");
        org.setCode("WM" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        organizationRepository.save(org);
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setName("Member");
        user.setRole(Role.USER);
        user.setOrganization(org);
        userRepository.save(user);

        String body = mvc.perform(get("/api/organizations"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode listed = StreamSupport.stream(json.readTree(body).spliterator(), false)
                .filter(o -> org.getCode().equals(o.path("code").asText()))
                .findFirst().orElseThrow();
        assertThat(listed.path("name").asText()).isEqualTo("With member");
        assertThat(listed.has("users")).isFalse();
        assertThat(listed.has("links")).isFalse();
    }
}
