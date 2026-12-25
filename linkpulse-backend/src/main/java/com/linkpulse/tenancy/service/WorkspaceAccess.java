package com.linkpulse.tenancy.service;

import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.entity.WorkspaceRole;

import java.util.UUID;

/** A workspace someone can use, and what they may do in it. */
public record WorkspaceAccess(UUID id, String name, String slug, WorkspaceRole role) {

    static WorkspaceAccess of(Workspace workspace, WorkspaceRole role) {
        return new WorkspaceAccess(workspace.getId(), workspace.getName(), workspace.getSlug(), role);
    }
}
