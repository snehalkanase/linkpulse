package com.linkpulse.tenancy.service;

import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.entity.WorkspaceRole;

import java.util.UUID;

/**
 * A workspace someone can use, and what they may do in it. With the organization's name, because
 * every organization has a workspace called Default.
 */
public record WorkspaceAccess(UUID id, String name, String slug, WorkspaceRole role, String organizationName) {

    static WorkspaceAccess of(Workspace workspace, WorkspaceRole role) {
        return new WorkspaceAccess(workspace.getId(), workspace.getName(), workspace.getSlug(), role,
                workspace.getOrganization().getName());
    }
}
