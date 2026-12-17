/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.kailash.sdk.driver.SlotDriver;
import java.util.Optional;

public final class AgentInstanceDeclarationValidator {

  private AgentInstanceDeclarationValidator() {}

  public static void validateDeclarations(
      AgentInstanceProperties properties,
      AgentDriverRegistry registry,
      LocalAgentInstanceCatalog catalog) {
    for (AgentInstanceProperties.Instance instance : properties.getInstances()) {
      Optional<SlotDriver> driver = registry.tryGet(instance.getCategory());
      if (driver.isEmpty()) {
        continue;
      }
      driver
          .get()
          .validateInstanceDeclaration(catalog.require(instance.getCategory(), instance.getName()));
    }
  }
}
