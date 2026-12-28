package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.NotFoundException;
import com.linkpulse.tenancy.dto.OrganizationResponse;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final WorkspaceRepository workspaceRepository;

    /** Creates an organization with its default workspace, but without members. */
    @Transactional
    public Organization create(String name) {
        Organization organization = new Organization();
        organization.setName(name);
        organizationRepository.save(organization);
        workspaceRepository.save(Workspace.defaultFor(organization));
        return organization;
    }

    @Transactional(readOnly = true)
    public OrganizationResponse get(OrgContext org) {
        return OrganizationResponse.of(find(org));
    }

    @Transactional
    public OrganizationResponse rename(OrgContext org, String name) {
        Organization organization = find(org);
        organization.setName(name);
        return OrganizationResponse.of(organization);
    }

    /**
     * Ends everyone's access and stops the short links, but keeps the data. MembershipService and
     * the redirect check deletedAt.
     */
    @Transactional
    public void delete(OrgContext org) {
        find(org).setDeletedAt(Instant.now());
    }

    private Organization find(OrgContext org) {
        return organizationRepository.findById(org.organizationId())
                .orElseThrow(() -> new NotFoundException("Organization not found."));
    }
}
