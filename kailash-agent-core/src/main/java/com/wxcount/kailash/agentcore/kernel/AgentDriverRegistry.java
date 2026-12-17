/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class AgentDriverRegistry {

  private final Map<String, SlotDriver> drivers = new ConcurrentHashMap<>();

  public AgentDriverRegistry(List<SlotDriver> driverBeans) {
    for (SlotDriver driver : driverBeans) {
      SlotDriver prev = drivers.putIfAbsent(driver.categoryId(), driver);
      if (prev != null) {
        throw new InternalErrorException(
            SystemErrorCode.CONFIGURATION_ERROR,
            "kailash agent category collision: category ["
                + driver.categoryId()
                + "] is registered by two driver implementations: "
                + prev.getClass().getName()
                + " and "
                + driver.getClass().getName());
      }
    }
  }

  public Optional<SlotDriver> tryGet(String category) {
    return Optional.ofNullable(drivers.get(category));
  }

  public Collection<SlotDriver> all() {
    return List.copyOf(drivers.values());
  }

  public Set<String> categories() {
    return Set.copyOf(drivers.keySet());
  }
}
