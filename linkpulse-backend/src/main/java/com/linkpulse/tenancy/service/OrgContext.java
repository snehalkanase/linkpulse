package com.linkpulse.tenancy.service;

import com.linkpulse.tenancy.entity.OrgRole;

import java.util.UUID;

/**
 * Who is calling, and their role in the organization they are logged in to (ADR-001).
 *
 * <p>For endpoints about the organization itself. Endpoints about the data in a workspace use
 * {@link TenantContext} instead. In the same way, a controller method that declares it as a
 * parameter only runs if the caller is a member.
 */
public record OrgContext(UUID userId, UUID organizationId, OrgRole role) {
}
