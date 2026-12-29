package com.linkpulse.link.service;

import com.linkpulse.link.repository.LinkRepository;
import com.linkpulse.tenancy.service.LinkCounter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
class RepositoryLinkCounter implements LinkCounter {

    private final LinkRepository linkRepository;

    @Override
    public long countLinks(UUID workspaceId) {
        return linkRepository.countByWorkspaceId(workspaceId);
    }
}
