package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.ForbiddenException;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * The one place that decides what a role may do (role matrix in ADR-001).
 *
 * <p>Endpoints name the action they need, for example
 * {@code @PreAuthorize("@policy.allows(#tenant, 'VIEW_LINKS')")}. Rules that depend on the link
 * itself are checked by the service, once it has loaded the link.
 */
@Service("policy")
public class PolicyService {

    public enum Action {
        /** See its name and slug. */
        VIEW_WORKSPACE,
        /** Change its name and slug. */
        MANAGE_WORKSPACE,
        /** See who is in the workspace, change their roles, remove them, and invite people. */
        MANAGE_MEMBERS,
        /** Only for owners and admins of the organization. */
        DELETE_WORKSPACE,
        /** Links, their analytics and the AI summary. */
        VIEW_LINKS,
        /** Create links and change your own. */
        MANAGE_OWN_LINKS,
        /** Change links created by anyone in the workspace. */
        MANAGE_ALL_LINKS
    }

    public enum OrgAction {
        /** See its name. */
        VIEW,
        /** Change its settings, and create workspaces. */
        MANAGE,
        DELETE
    }

    public boolean allowsInOrganization(OrgContext org, OrgAction action) {
        return switch (org.role()) {
            case OWNER -> true;
            case ADMIN -> action != OrgAction.DELETE;
            case MEMBER -> action == OrgAction.VIEW;
        };
    }

    public boolean allows(TenantContext tenant, Action action) {
        return switch (action) {
            case VIEW_WORKSPACE, VIEW_LINKS -> true;
            case MANAGE_OWN_LINKS -> tenant.role() != WorkspaceRole.VIEWER;
            case MANAGE_ALL_LINKS, MANAGE_WORKSPACE, MANAGE_MEMBERS -> tenant.role() == WorkspaceRole.ADMIN;
            case DELETE_WORKSPACE -> tenant.orgRole().isAdminOfEveryWorkspace();
        };
    }

    /** @param creatorId who created the link; null for links from before logins existed */
    public void requireLinkManager(TenantContext tenant, UUID creatorId) {
        boolean ownLink = tenant.userId().equals(creatorId);
        if (!allows(tenant, ownLink ? Action.MANAGE_OWN_LINKS : Action.MANAGE_ALL_LINKS)) {
            throw new ForbiddenException("You can only change links you created.");
        }
    }
}
