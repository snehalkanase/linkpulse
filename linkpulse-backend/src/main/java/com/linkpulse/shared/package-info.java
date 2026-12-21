/**
 * Code every module may use: configuration, error types, persistence base classes and web helpers.
 * An open module: all of its packages are available to the other modules.
 */
@ApplicationModule(type = ApplicationModule.Type.OPEN)
package com.linkpulse.shared;

import org.springframework.modulith.ApplicationModule;
