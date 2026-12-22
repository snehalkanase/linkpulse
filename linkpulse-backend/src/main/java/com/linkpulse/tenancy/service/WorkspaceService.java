package com.linkpulse.tenancy.service;

import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WorkspaceService {

    private final WorkspaceRepository workspaceRepository;

    /** Every organization has one: V4 created it for older organizations, OrganizationService for new ones. */
    @Transactional(readOnly = true)
    public Workspace defaultWorkspaceOf(UUID organizationId) {
        return workspaceRepository.findByOrganizationIdAndSlug(organizationId, Workspace.DEFAULT_SLUG)
                .orElseThrow(() -> new IllegalStateException(
                        "Organization " + organizationId + " has no default workspace"));
    }
}
