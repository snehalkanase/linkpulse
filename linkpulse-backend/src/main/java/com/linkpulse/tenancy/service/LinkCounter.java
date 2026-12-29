package com.linkpulse.tenancy.service;

import java.util.UUID;

/**
 * How many links a workspace has. Links belong to the link module, which implements this. Keeping
 * the interface here means tenancy does not depend on link, so the two modules do not form a cycle.
 */
public interface LinkCounter {

    long countLinks(UUID workspaceId);
}
