package com.linkpulse;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Each top-level package (identity, tenancy, link, ...) is a module. This fails the build when
 * modules depend on each other in a cycle, or when one module uses a package of another module
 * that the other module has not made available (see the package-info.java files).
 * No database or Spring context is needed: it only analyses the compiled classes.
 */
class ModuleStructureTests {

    private final ApplicationModules modules = ApplicationModules.of(LinkpulseBackendApplication.class);

    @Test
    void modulesRespectTheirBoundaries() {
        modules.verify();
    }
}
