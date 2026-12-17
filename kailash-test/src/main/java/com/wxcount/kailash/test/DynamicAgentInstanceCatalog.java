/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class DynamicAgentInstanceCatalog implements InstanceCatalog {

  private final Map<String, Map<String, InstanceHandle>> byCategory = new ConcurrentHashMap<>();

  public void declare(InstanceHandle handle) {
    byCategory
        .computeIfAbsent(handle.category(), key -> new ConcurrentHashMap<>())
        .put(handle.name(), handle);
  }

  public void forget(String category, String name) {
    Map<String, InstanceHandle> bucket = byCategory.get(category);
    if (bucket != null) {
      bucket.remove(name);
    }
  }

  @Override
  public InstanceHandle require(String category, String name) {
    return find(category, name)
        .orElseThrow(
            () ->
                new BadRequestException(
                    KailashErrorCode.INVALID_ARGUMENT,
                    "instance "
                        + category
                        + "/"
                        + name
                        + " is not declared in the embedded agent test catalog"
                        + " (declare it via the IT registration channel when registering the"
                        + " ka_instance row)"));
  }

  @Override
  public Optional<InstanceHandle> find(String category, String name) {
    return Optional.ofNullable(byCategory.getOrDefault(category, Map.of()).get(name));
  }

  @Override
  public List<InstanceHandle> list(String category) {
    return List.copyOf(byCategory.getOrDefault(category, Map.of()).values());
  }
}
