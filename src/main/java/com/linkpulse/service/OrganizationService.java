package com.linkpulse.service;

import com.linkpulse.exception.ConflictException;
import com.linkpulse.entities.Organization;
import com.linkpulse.repositories.OrganizationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;

    public OrganizationService(OrganizationRepository organizationRepository) {
        this.organizationRepository = organizationRepository;
    }

    @Transactional
    public Organization createOrganization(Organization organization) {
        if (organizationRepository.existsByCode(organization.getCode())) {
            throw new ConflictException(
                    "Organization code already exists: " + organization.getCode()
            );
        }

        return organizationRepository.save(organization);
    }

    @Transactional(readOnly = true)
    public List<Organization> getAllOrganizations() {
        return organizationRepository.findAll();
    }
}