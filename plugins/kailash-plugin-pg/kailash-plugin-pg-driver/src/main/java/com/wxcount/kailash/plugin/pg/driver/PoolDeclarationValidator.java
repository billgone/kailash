/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class PoolDeclarationValidator {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private PoolDeclarationValidator() {}

  static void validate(InstanceHandle instance, int maxCapacity) {
    boolean enabled =
        Boolean.parseBoolean(instance.attributes().get(InstanceHandle.POOL_ENABLED_ATTRIBUTE));
    String poolJson = instance.attributes().get(InstanceHandle.POOL_ATTRIBUTE);
    String endpoint = instance.attributes().get(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE);
    validateInstanceCapacity(instance, maxCapacity);
    if (!enabled && poolJson == null) {
      return;
    }
    if (poolJson == null) {
      throw invalid(instance, "EMPTY_POOL is enabled but pool is missing");
    }
    if (enabled && (endpoint == null || endpoint.isBlank())) {
      throw invalid(instance, "EMPTY_POOL is enabled but poolEndpoint is missing");
    }
    JsonNode pool;
    try {
      pool = MAPPER.readTree(poolJson);
    } catch (RuntimeException e) {
      throw invalid(instance, "pool declaration is not valid JSON: " + e.getMessage());
    }
    if (pool == null || !pool.isObject()) {
      throw invalid(instance, "pool declaration must be a JSON object");
    }
    JsonNode capacity = pool.get("capacity");
    if (capacity == null || !capacity.isInt() || capacity.intValue() < 1) {
      throw invalid(instance, "pool.capacity must be a positive integer");
    }
    if (capacity.intValue() > maxCapacity) {
      throw invalid(instance, "pool.capacity must be <= driver.maxCapacity()");
    }
    JsonNode warmup = pool.get("warmup");
    if (warmup == null || !warmup.isArray() || warmup.isEmpty()) {
      throw invalid(instance, "pool.warmup must not be empty");
    }
    java.util.Set<String> groups = new java.util.HashSet<>();
    long total = 0;
    for (JsonNode group : warmup) {
      JsonNode count = group.get("count");
      if (count == null || !count.isInt() || count.intValue() <= 0) {
        throw invalid(instance, "pool.warmup count must be positive");
      }
      JsonNode suffixNode = group.get("schemaSuffix");
      String suffix = suffixNode == null || !suffixNode.isString() ? null : suffixNode.asString();
      if (suffix == null || !suffix.matches("^[a-zA-Z_][a-zA-Z0-9_]*$") || suffix.length() > 51) {
        throw invalid(
            instance,
            "pool.warmup schemaSuffix must match ^[a-zA-Z_][a-zA-Z0-9_]*$ and be <= 51 chars");
      }
      boolean csp = group.path("createSchemaPrivilege").asBoolean();
      if (!groups.add(suffix + '\0' + csp)) {
        throw invalid(instance, "duplicate pool.warmup group: " + suffix);
      }
      total += count.intValue();
      if (total > capacity.intValue()) {
        throw invalid(instance, "pool.warmup count sum must be <= pool.capacity");
      }
    }
  }

  private static void validateInstanceCapacity(InstanceHandle instance, int maxCapacity) {
    String declared = instance.attributes().get(InstanceHandle.CAPACITY_ATTRIBUTE);
    if (declared == null) {
      return;
    }
    int capacity;
    try {
      capacity = Integer.parseInt(declared);
    } catch (NumberFormatException e) {
      throw invalid(instance, "capacity must be a positive integer");
    }
    if (capacity < 1) {
      throw invalid(instance, "capacity must be a positive integer");
    }
    if (capacity > maxCapacity) {
      throw invalid(instance, "capacity must be <= driver.maxCapacity()");
    }
  }

  private static BadRequestException invalid(InstanceHandle instance, String reason) {
    return new BadRequestException(
        KailashErrorCode.INVALID_ARGUMENT,
        "invalid pool declaration for instance " + instance.name() + ": " + reason);
  }
}
