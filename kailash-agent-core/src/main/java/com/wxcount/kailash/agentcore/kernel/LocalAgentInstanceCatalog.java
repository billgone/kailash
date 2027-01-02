/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

public class LocalAgentInstanceCatalog implements InstanceCatalog {

  private final Map<String, Map<String, InstanceHandle>> byCategory = new ConcurrentHashMap<>();

  public LocalAgentInstanceCatalog(AgentInstanceProperties properties) {
    for (AgentInstanceProperties.Instance instance : properties.getInstances()) {
      byCategory
          .computeIfAbsent(instance.getCategory(), key -> new ConcurrentHashMap<>())
          .put(instance.getName(), toHandle(properties, instance));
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
                        + " is not declared in this agent's configuration (agent.instances);"
                        + " the instruction cannot be executed here"));
  }

  @Override
  public Optional<InstanceHandle> find(String category, String name) {
    return Optional.ofNullable(byCategory.getOrDefault(category, Map.of()).get(name));
  }

  @Override
  public List<InstanceHandle> list(String category) {
    return List.copyOf(byCategory.getOrDefault(category, Map.of()).values());
  }

  private static InstanceHandle toHandle(
      AgentInstanceProperties properties, AgentInstanceProperties.Instance instance) {
    Map<String, String> attributes =
        instance.getAttributes() == null
            ? new ConcurrentHashMap<>()
            : new ConcurrentHashMap<>(instance.getAttributes());
    if (instance.getCapacity() != null) {
      attributes.put(InstanceHandle.CAPACITY_ATTRIBUTE, Integer.toString(instance.getCapacity()));
    }
    if (StringUtils.hasText(properties.getPublicBaseUrl())) {
      attributes.putIfAbsent(
          InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE, properties.getPublicBaseUrl());
    }
    if ("postgresql".equals(instance.getCategory())) {
      attributes.put(
          InstanceHandle.POOL_ENABLED_ATTRIBUTE,
          Boolean.toString(properties.getPool().getEmpty().isEnabled()));
    }
    if (StringUtils.hasText(instance.getPoolEndpoint())) {
      attributes.put(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE, instance.getPoolEndpoint());
    }
    if (instance.getPool() != null) {
      attributes.put(
          InstanceHandle.POOL_ATTRIBUTE,
          JsonMapper.builder().build().writeValueAsString(instance.getPool()));
    }
    return new InstanceHandle(
        instance.getName(),
        instance.getCategory(),
        instance.getVersion(),
        instance.getEndpoint(),
        instance.getManagementUrl(),
        adminCredentials(instance),
        attributes);
  }

  private static SlotCredentials adminCredentials(AgentInstanceProperties.Instance instance) {
    if (StringUtils.hasText(instance.getAdminToken())) {
      return new SlotCredentials(null, null, instance.getAdminToken());
    }
    if (StringUtils.hasText(instance.getAdminUsername())) {
      return new SlotCredentials(instance.getAdminUsername(), instance.getAdminPassword(), null);
    }
    return null;
  }

  public int size() {
    return byCategory.values().stream().mapToInt(Map::size).sum();
  }
}
