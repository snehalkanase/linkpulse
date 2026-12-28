package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.ForbiddenException;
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
        /** Change its settings. */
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
        return switch (tenant.role()) {
            case ADMIN -> true;
            case MEMBER -> action == Action.VIEW_LINKS || action == Action.MANAGE_OWN_LINKS;
            case VIEWER -> action == Action.VIEW_LINKS;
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
