package com.linkpulse.tenancy.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Finds accounts. Users belong to the identity module, which implements this. Keeping the interface
 * here means tenancy does not depend on identity, so the two modules do not form a cycle.
 */
public interface UserDirectory {

    /** @param email in lower case */
    Optional<UUID> findIdByEmail(String email);
}
