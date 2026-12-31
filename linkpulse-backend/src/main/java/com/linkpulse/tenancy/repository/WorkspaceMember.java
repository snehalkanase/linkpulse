package com.linkpulse.tenancy.repository;

import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.WorkspaceRole;

import java.util.UUID;

/**
 * Someone who can use a workspace.
 *
 * @param membershipRole null for an owner or admin of the organization who has no membership
 */
public record WorkspaceMember(UUID userId, OrgRole orgRole, WorkspaceRole membershipRole) {

    /** What they may do in the workspace (ADR-001). */
    public WorkspaceRole role() {
        return orgRole.isAdminOfEveryWorkspace() ? WorkspaceRole.ADMIN : membershipRole;
    }
}
