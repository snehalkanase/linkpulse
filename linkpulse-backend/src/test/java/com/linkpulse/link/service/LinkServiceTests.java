package com.linkpulse.link.service;

import com.linkpulse.link.service.ClickCounter;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.link.dto.CreateLinkRequest;
import com.linkpulse.link.repository.LinkRepository;
import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.service.WorkspaceService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LinkServiceTests {

    private final LinkRepository linkRepository = mock(LinkRepository.class);
    private final LinkService linkService = new LinkService(linkRepository, mock(UserRepository.class),
            mock(OrganizationRepository.class), mock(WorkspaceService.class), mock(ClickCounter.class),
            new AppProperties("http://localhost:8080", "http://localhost:8080", null));

    /** links.title holds 255 characters, while a valid destination URL can be up to 2048. */
    @Test
    void defaultTitleFromLongUrlFitsTheColumn() {
        when(linkRepository.save(any())).then(returnsFirstArg());
        String url = "https://example.com/" + "x".repeat(400);

        var response = linkService.createLink(CreateLinkRequest.builder().originalUrl(url).build(), null, null);

        assertThat(response.getOriginalUrl()).isEqualTo(url);
        assertThat(response.getTitle()).isEqualTo(url.substring(0, 255));
    }
}
