package com.linkpulse.link.service;

import com.linkpulse.link.service.ClickCounter;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.link.dto.CreateLinkRequest;
import com.linkpulse.link.repository.LinkRepository;
import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import com.linkpulse.tenancy.service.PolicyService;
import com.linkpulse.tenancy.service.TenantContext;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LinkServiceTests {

    private final LinkRepository linkRepository = mock(LinkRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final LinkService linkService = new LinkService(linkRepository, userRepository,
            mock(OrganizationRepository.class), mock(WorkspaceRepository.class), new PolicyService(), mock(ClickCounter.class),
            new AppProperties("http://localhost:8080", "http://localhost:8080", null));

    /** links.title holds 255 characters, while a valid destination URL can be up to 2048. */
    @Test
    void defaultTitleFromLongUrlFitsTheColumn() {
        when(linkRepository.save(any())).then(returnsFirstArg());
        User creator = new User();
        creator.setVerified(true);
        when(userRepository.getReferenceById(any())).thenReturn(creator);
        String url = "https://example.com/" + "x".repeat(400);

        TenantContext tenant = new TenantContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), WorkspaceRole.MEMBER, OrgRole.MEMBER);

        var response = linkService.createLink(CreateLinkRequest.builder().originalUrl(url).build(), tenant);

        assertThat(response.getOriginalUrl()).isEqualTo(url);
        assertThat(response.getTitle()).isEqualTo(url.substring(0, 255));
    }
}
