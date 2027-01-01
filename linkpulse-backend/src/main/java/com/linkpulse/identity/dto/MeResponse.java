package com.linkpulse.identity.dto;

import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.service.WorkspaceAccess;

import java.util.List;
import java.util.UUID;

/**
 * The logged-in user, and where they may do what.
 *
 * @param user         while {@code emailVerified} is false, they can't create links
 * @param organization the one they log in to
 * @param workspaces   in that organization, and in others they were invited to
 */
public record MeResponse(UserInfo user, OrganizationInfo organization, List<WorkspaceAccess> workspaces) {

    public record UserInfo(UUID id, String email, String name, boolean emailVerified) {
    }

    public record OrganizationInfo(UUID id, String name, OrgRole role) {
    }
}
