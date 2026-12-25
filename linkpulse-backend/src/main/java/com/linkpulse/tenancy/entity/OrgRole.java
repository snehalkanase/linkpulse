package com.linkpulse.tenancy.entity;

/** A user's role in an organization. Owners and admins act as ADMIN in all its workspaces (ADR-001). */
public enum OrgRole {
    OWNER,
    ADMIN,
    MEMBER;

    public boolean isAdminOfEveryWorkspace() {
        return this == OWNER || this == ADMIN;
    }
}
