package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.BadRequestException;
import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final WorkspaceRepository workspaceRepository;

    public OrganizationService(OrganizationRepository organizationRepository,
                               WorkspaceRepository workspaceRepository) {
        this.organizationRepository = organizationRepository;
        this.workspaceRepository = workspaceRepository;
    }

    @Transactional
    public Organization createOrganization(Organization organization) {
        // Stored trimmed and upper-case (also enforced by the database, V3): registration
        // upper-cases the code it looks up, so this is what makes a code joinable.
        organization.setCode(normalizeCode(organization.getCode()));

        if (organizationRepository.existsByCode(organization.getCode())) {
            throw new ConflictException(
                    "Organization code already exists: " + organization.getCode()
            );
        }

        Organization saved = organizationRepository.save(organization);
        workspaceRepository.save(Workspace.defaultFor(saved));
        return saved;
    }

    private static String normalizeCode(String code) {
        if (code == null || code.isBlank()) {
            throw new BadRequestException("Organization code is required.");
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public List<Organization> getAllOrganizations() {
        return organizationRepository.findAll();
    }
}