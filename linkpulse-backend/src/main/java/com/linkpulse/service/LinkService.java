package com.linkpulse.service;

import com.linkpulse.exception.ConflictException;
import com.linkpulse.exception.NotFoundException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.dto.CreateLinkRequest;
import com.linkpulse.dto.LinkResponse;
import com.linkpulse.dto.PageResponse;
import com.linkpulse.dto.UpdateLinkRequest;
import com.linkpulse.entities.Link;
import com.linkpulse.entities.Organization;
import com.linkpulse.entities.User;
import com.linkpulse.repositories.LinkClickRepository;
import com.linkpulse.repositories.LinkRepository;
import com.linkpulse.repositories.OrganizationRepository;
import com.linkpulse.repositories.UserRepository;
import com.linkpulse.util.Base62Encoder;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LinkService {

    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_PAGE_SIZE = 100;

    private final LinkRepository linkRepository;
    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final LinkClickRepository linkClickRepository;
    private final AppProperties appProperties;

    @Transactional
    public LinkResponse createLink(CreateLinkRequest request, UUID userId, UUID orgId) {
        String shortCode;
        if (request.getCustomAlias() != null && !request.getCustomAlias().trim().isEmpty()) {
            shortCode = request.getCustomAlias().trim();
            if (linkRepository.existsByShortUrl(shortCode)) {
                throw new ConflictException("Custom alias '" + shortCode + "' is already in use.");
            }
        } else {
            do {
                shortCode = Base62Encoder.generateRandomCode(6);
            } while (linkRepository.existsByShortUrl(shortCode));
        }

        User user = null;
        if (userId != null) {
            user = userRepository.findById(userId).orElse(null);
        }

        Organization org = null;
        if (orgId != null) {
            org = organizationRepository.findById(orgId).orElse(null);
        } else if (user != null) {
            org = user.getOrganization();
        }

        Link link = new Link();
        link.setOriginalUrl(request.getOriginalUrl());
        link.setShortUrl(shortCode);
        link.setTitle(request.getTitle() != null && !request.getTitle().isBlank() ? request.getTitle()
                : defaultTitle(request.getOriginalUrl()));
        link.setIsActive(true);
        link.setExpiresAt(request.getExpiresAt());
        link.setCreatedBy(user);
        link.setOrganization(org);

        Link saved = linkRepository.save(link);
        return mapToResponse(saved, 0L);
    }

    @Transactional(readOnly = true)
    public LinkResponse getLinkById(UUID id) {
        Link link = linkRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Link not found with id: " + id));
        long clickCount = linkClickRepository.countByLinkId(link.getId());
        return mapToResponse(link, clickCount);
    }

    @Transactional(readOnly = true)
    public Link getLinkEntityByShortCode(String shortCode) {
        return linkRepository.findByShortUrl(shortCode)
                .orElseThrow(() -> new NotFoundException("Link not found with code: " + shortCode));
    }

    @Transactional(readOnly = true)
    public PageResponse<LinkResponse> listOrganizationLinks(UUID orgId, String search, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE), Sort.by("createdAt").descending());
        Page<Link> linkPage;

        if (search != null && !search.trim().isEmpty()) {
            linkPage = linkRepository.searchOrganizationLinks(orgId, search.trim(), pageRequest);
        } else {
            linkPage = linkRepository.findByOrganizationId(orgId, pageRequest);
        }

        return PageResponse.from(linkPage.map(link -> {
            long clickCount = linkClickRepository.countByLinkId(link.getId());
            return mapToResponse(link, clickCount);
        }));
    }

    @Transactional
    public LinkResponse updateLink(UUID id, UpdateLinkRequest request) {
        Link link = linkRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Link not found with id: " + id));

        if (request.getOriginalUrl() != null) {
            link.setOriginalUrl(request.getOriginalUrl());
        }
        if (request.getTitle() != null) {
            link.setTitle(request.getTitle());
        }
        if (request.getIsActive() != null) {
            link.setIsActive(request.getIsActive());
        }
        if (request.getExpiresAt() != null) {
            link.setExpiresAt(request.getExpiresAt());
        }

        Link updated = linkRepository.save(link);
        long clickCount = linkClickRepository.countByLinkId(updated.getId());
        return mapToResponse(updated, clickCount);
    }

    @Transactional
    public LinkResponse toggleLinkActive(UUID id) {
        Link link = linkRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Link not found with id: " + id));
        link.setIsActive(!Boolean.TRUE.equals(link.getIsActive()));
        Link updated = linkRepository.save(link);
        long clickCount = linkClickRepository.countByLinkId(updated.getId());
        return mapToResponse(updated, clickCount);
    }

    @Transactional
    public void deleteLink(UUID id) {
        if (!linkRepository.existsById(id)) {
            throw new NotFoundException("Link not found with id: " + id);
        }
        linkRepository.deleteById(id);
    }

    /** The URL itself, cut to fit the title column. */
    private static String defaultTitle(String url) {
        return url != null && url.length() > MAX_TITLE_LENGTH ? url.substring(0, MAX_TITLE_LENGTH) : url;
    }

    private LinkResponse mapToResponse(Link link, long clickCount) {
        return LinkResponse.builder()
                .id(link.getId())
                .shortCode(link.getShortUrl())
                .shortUrl(appProperties.shortLinkFor(link.getShortUrl()))
                .originalUrl(link.getOriginalUrl())
                .title(link.getTitle())
                .isActive(link.getIsActive())
                .expiresAt(link.getExpiresAt())
                .createdAt(link.getCreatedAt())
                .totalClicks(clickCount)
                .build();
    }
}
