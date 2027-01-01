package com.linkpulse.link.service;

import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.link.dto.CreateLinkRequest;
import com.linkpulse.link.dto.LinkResponse;
import com.linkpulse.link.dto.UpdateLinkRequest;
import com.linkpulse.link.entity.Link;
import com.linkpulse.link.repository.LinkRepository;
import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.shared.exception.ForbiddenException;
import com.linkpulse.shared.exception.GoneException;
import com.linkpulse.shared.exception.NotFoundException;
import com.linkpulse.shared.web.PageResponse;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import com.linkpulse.tenancy.service.PolicyService;
import com.linkpulse.tenancy.service.TenantContext;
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
    private final WorkspaceRepository workspaceRepository;
    private final PolicyService policy;
    private final ClickCounter clickCounter;
    private final AppProperties appProperties;

    @Transactional
    public LinkResponse createLink(CreateLinkRequest request, TenantContext tenant) {
        User creator = userRepository.getReferenceById(tenant.userId());
        if (!creator.isVerified()) {
            throw new ForbiddenException("Confirm your email address before you create links.");
        }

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

        Link link = new Link();
        link.setOriginalUrl(request.getOriginalUrl());
        link.setShortUrl(shortCode);
        link.setTitle(request.getTitle() != null && !request.getTitle().isBlank() ? request.getTitle()
                : defaultTitle(request.getOriginalUrl()));
        link.setIsActive(true);
        link.setExpiresAt(request.getExpiresAt());
        link.setCreatedBy(creator);
        // Only the ids are needed, and TenantContext has already checked them.
        link.setOrganization(organizationRepository.getReferenceById(tenant.organizationId()));
        link.setWorkspace(workspaceRepository.getReferenceById(tenant.workspaceId()));

        Link saved = linkRepository.save(link);
        return mapToResponse(saved, 0L);
    }

    @Transactional(readOnly = true)
    public LinkResponse getLinkById(UUID id, TenantContext tenant) {
        Link link = findLink(id, tenant);
        long clickCount = clickCounter.countClicks(link.getId());
        return mapToResponse(link, clickCount);
    }

    @Transactional(readOnly = true)
    public Link getLinkEntityByShortCode(String shortCode) {
        Link link = linkRepository.findByShortUrl(shortCode)
                .orElseThrow(() -> new NotFoundException("Link not found with code: " + shortCode));
        if (link.getOrganization().getDeletedAt() != null || link.getWorkspace().getDeletedAt() != null) {
            throw new GoneException("This link has been disabled.");
        }
        return link;
    }

    @Transactional(readOnly = true)
    public PageResponse<LinkResponse> listLinks(TenantContext tenant, String search, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE), Sort.by("createdAt").descending());
        Page<Link> linkPage;

        if (search != null && !search.trim().isEmpty()) {
            linkPage = linkRepository.searchInWorkspace(tenant.workspaceId(), search.trim(), pageRequest);
        } else {
            linkPage = linkRepository.findByWorkspaceId(tenant.workspaceId(), pageRequest);
        }

        return PageResponse.from(linkPage.map(link -> {
            long clickCount = clickCounter.countClicks(link.getId());
            return mapToResponse(link, clickCount);
        }));
    }

    @Transactional
    public LinkResponse updateLink(UUID id, UpdateLinkRequest request, TenantContext tenant) {
        Link link = findLinkToChange(id, tenant);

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
        long clickCount = clickCounter.countClicks(updated.getId());
        return mapToResponse(updated, clickCount);
    }

    @Transactional
    public LinkResponse toggleLinkActive(UUID id, TenantContext tenant) {
        Link link = findLinkToChange(id, tenant);
        link.setIsActive(!Boolean.TRUE.equals(link.getIsActive()));
        Link updated = linkRepository.save(link);
        long clickCount = clickCounter.countClicks(updated.getId());
        return mapToResponse(updated, clickCount);
    }

    @Transactional
    public void deleteLink(UUID id, TenantContext tenant) {
        linkRepository.delete(findLinkToChange(id, tenant));
    }

    /** A link in another workspace gets the same 404 as one that doesn't exist. */
    private Link findLink(UUID id, TenantContext tenant) {
        return linkRepository.findByIdAndWorkspaceId(id, tenant.workspaceId())
                .orElseThrow(() -> new NotFoundException("Link not found with id: " + id));
    }

    /** Only links the caller may change: their own, or any link for an ADMIN. */
    private Link findLinkToChange(UUID id, TenantContext tenant) {
        Link link = findLink(id, tenant);
        policy.requireLinkManager(tenant, link.getCreatedBy() == null ? null : link.getCreatedBy().getId());
        return link;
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
