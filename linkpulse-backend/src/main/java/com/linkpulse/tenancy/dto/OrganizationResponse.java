package com.linkpulse.tenancy.dto;

import com.linkpulse.tenancy.entity.Organization;

import java.time.Instant;
import java.util.UUID;

public record OrganizationResponse(UUID id, String name, Instant createdAt) {

    public static OrganizationResponse of(Organization organization) {
        return new OrganizationResponse(organization.getId(), organization.getName(), organization.getCreatedAt());
    }
}
