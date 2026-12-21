package com.linkpulse.link.service;

import java.util.UUID;

/**
 * How many clicks a link has had. The link module needs the number, but clicks belong to the
 * analytics module, which implements this. Keeping the interface here means link does not
 * depend on analytics, so the two modules do not form a cycle.
 */
public interface ClickCounter {

    long countClicks(UUID linkId);
}
