package com.linkpulse.tenancy.dto;

import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.WorkspaceRole;

import java.util.UUID;

/**
 * @param role             in this workspace
 * @param organizationRole for OWNER and ADMIN, the role in the workspace is always ADMIN and can't be changed
 */
public record MemberResponse(UUID userId, String name, String email, WorkspaceRole role, OrgRole organizationRole) {
}
