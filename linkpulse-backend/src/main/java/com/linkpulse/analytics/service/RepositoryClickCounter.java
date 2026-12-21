package com.linkpulse.analytics.service;

import com.linkpulse.analytics.repository.LinkClickRepository;
import com.linkpulse.link.service.ClickCounter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Counts stored clicks for the link module (see {@link ClickCounter}). */
@Component
@RequiredArgsConstructor
class RepositoryClickCounter implements ClickCounter {

    private final LinkClickRepository linkClickRepository;

    @Override
    public long countClicks(UUID linkId) {
        return linkClickRepository.countByLinkId(linkId);
    }
}
