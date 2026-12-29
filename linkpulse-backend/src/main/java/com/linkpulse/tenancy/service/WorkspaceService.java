package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.shared.exception.NotFoundException;
import com.linkpulse.tenancy.dto.CreateWorkspaceRequest;
import com.linkpulse.tenancy.dto.UpdateWorkspaceRequest;
import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WorkspaceService {

    private final WorkspaceRepository workspaceRepository;
    private final OrganizationRepository organizationRepository;
    private final LinkCounter linkCounter;

    /** The workspace a new organization starts with. Later, someone may have renamed or deleted it. */
    @Transactional(readOnly = true)
    public Workspace defaultWorkspaceOf(UUID organizationId) {
        return workspaceRepository.findByOrganizationIdAndSlugAndDeletedAtIsNull(organizationId, Workspace.DEFAULT_SLUG)
                .orElseThrow(() -> new IllegalStateException(
                        "Organization " + organizationId + " has no default workspace"));
    }

    /** Whoever may create one is an owner or admin of the organization, so ADMIN in it (ADR-001). */
    @Transactional
    public WorkspaceAccess create(OrgContext org, CreateWorkspaceRequest request) {
        requireFreeSlug(org.organizationId(), request.slug());
        Workspace workspace = new Workspace();
        workspace.setOrganization(organizationRepository.getReferenceById(org.organizationId()));
        workspace.setName(request.name());
        workspace.setSlug(request.slug());
        return WorkspaceAccess.of(workspaceRepository.save(workspace), WorkspaceRole.ADMIN);
    }

    @Transactional(readOnly = true)
    public WorkspaceAccess get(TenantContext tenant) {
        return WorkspaceAccess.of(find(tenant), tenant.role());
    }

    @Transactional
    public WorkspaceAccess update(TenantContext tenant, UpdateWorkspaceRequest request) {
        Workspace workspace = find(tenant);
        if (request.name() != null) {
            workspace.setName(request.name());
        }
        if (request.slug() != null && !request.slug().equals(workspace.getSlug())) {
            requireFreeSlug(tenant.organizationId(), request.slug());
            workspace.setSlug(request.slug());
        }
        return WorkspaceAccess.of(workspace, tenant.role());
    }

    /**
     * Ends everyone's access and stops the short links, but keeps the data. MembershipService and
     * the redirect check deletedAt.
     */
    @Transactional
    public void delete(TenantContext tenant, boolean force) {
        Workspace workspace = find(tenant);
        long links = linkCounter.countLinks(tenant.workspaceId());
        if (links > 0 && !force) {
            throw new ConflictException("This workspace has links (" + links + "). Their short links stop working"
                    + " if you delete it. Add ?force=true to delete it anyway.");
        }
        workspace.setDeletedAt(Instant.now());
    }

    private Workspace find(TenantContext tenant) {
        return workspaceRepository.findByIdAndDeletedAtIsNull(tenant.workspaceId())
                .orElseThrow(() -> new NotFoundException("Workspace not found."));
    }

    private void requireFreeSlug(UUID organizationId, String slug) {
        if (workspaceRepository.findByOrganizationIdAndSlugAndDeletedAtIsNull(organizationId, slug).isPresent()) {
            throw new ConflictException("Another workspace already uses the slug '" + slug + "'.");
        }
    }
}
