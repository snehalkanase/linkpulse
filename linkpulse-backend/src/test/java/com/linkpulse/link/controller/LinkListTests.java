package com.linkpulse.link.controller;

import com.linkpulse.link.service.ClickCounter;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.link.entity.Link;
import com.linkpulse.link.repository.LinkRepository;
import com.linkpulse.link.service.LinkService;
import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.shared.config.SecurityConfig;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.PolicyService;
import com.linkpulse.tenancy.service.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/v1/links: response format and paging limits (real LinkService, no database). */
@WebMvcTest(LinkController.class)
@Import({LinkService.class, PolicyService.class, SecurityConfig.class})
@EnableConfigurationProperties(AppProperties.class)
class LinkListTests {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID WORKSPACE_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private LinkRepository linkRepository;

    @MockitoBean
    private ClickCounter clickCounter;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private MembershipService membershipService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private OrganizationRepository organizationRepository;

    @MockitoBean
    private WorkspaceRepository workspaceRepository;

    @BeforeEach
    void oneLinkOutOfFortyOne() {
        when(membershipService.enterWorkspace(WORKSPACE_ID, USER_ID)).thenReturn(
                new TenantContext(USER_ID, UUID.randomUUID(), WORKSPACE_ID, WorkspaceRole.VIEWER, OrgRole.MEMBER));
        Link link = new Link();
        link.setId(UUID.randomUUID());
        link.setShortUrl("abc123");
        when(linkRepository.findByWorkspaceId(eq(WORKSPACE_ID), any()))
                .thenAnswer(call -> new PageImpl<>(List.of(link), call.getArgument(1, Pageable.class), 41));
    }

    @Test
    void responseHasOnlyOurOwnFields() throws Exception {
        mvc.perform(listLinks().param("page", "2").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys()", containsInAnyOrder("items", "page", "size", "totalItems")))
                .andExpect(jsonPath("$.items[0].shortCode").value("abc123"))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalItems").value(41));
    }

    @Test
    void defaultsToTheFirstTenLinks() throws Exception {
        mvc.perform(listLinks())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10));
    }

    @ParameterizedTest
    @CsvSource({"1,1", "100,100", "101,100", "10000,100"})
    void sizeIsCappedAt100(String requested, int used) throws Exception {
        mvc.perform(listLinks().param("size", requested))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(used));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(linkRepository).findByWorkspaceId(eq(WORKSPACE_ID), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(used);
    }

    /** The last case is a page so far out that its row offset no longer fits the database query. */
    @ParameterizedTest
    @CsvSource({"size,0", "size,-1", "page,-1", "page,2147483647"})
    void invalidPagingReturns400(String parameter, String value) throws Exception {
        mvc.perform(listLinks().param(parameter, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed."))
                .andExpect(jsonPath("$.errors." + parameter).isNotEmpty());

        verifyNoInteractions(linkRepository);
    }

    private static MockHttpServletRequestBuilder listLinks() {
        return get("/api/v1/links").header("X-Workspace-Id", WORKSPACE_ID)
                .with(jwt().jwt(token -> token.subject(USER_ID.toString())));
    }
}
