package com.linkpulse.service;

import com.linkpulse.exception.BadRequestException;
import com.linkpulse.exception.ConflictException;
import com.linkpulse.entities.Organization;
import com.linkpulse.repositories.OrganizationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;

    public OrganizationService(OrganizationRepository organizationRepository) {
        this.organizationRepository = organizationRepository;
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

        return organizationRepository.save(organization);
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