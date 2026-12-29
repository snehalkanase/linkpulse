package com.linkpulse.tenancy.service;

import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.WorkspaceRole;

import java.util.UUID;

/**
 * Who is calling, which workspace they are working in, and what they may do there (ADR-001).
 *
 * <p>A controller method that declares it as a parameter only runs if the caller has access to the
 * workspace. Pass it on to the service, and use its ids instead of any that the client sends.
 *
 * @param role    the role in this workspace; ADMIN for owners and admins of the organization
 * @param orgRole the role in the workspace's organization
 */
public record TenantContext(UUID userId, UUID organizationId, UUID workspaceId, WorkspaceRole role,
                            OrgRole orgRole) {
}
