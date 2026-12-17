/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

/**
 * Helper utility class for Kailash Redis slots.
 *
 * <p>Provides parsing logic specific to the redis category (e.g. extracting the dbIndex from a
 * resourceName). Such category-specific logic should not go into the generic wrapper {@code
 * com.wxcount.kailash.client.test.KailashSlot} (the client-java test facility).
 *
 * @author kailash-plugin-redis
 * @since 1.0
 */
public final class KailashRedisSupport {

  private KailashRedisSupport() {}

  /**
   * Parses the dbIndex from a redis slot's resourceName.
   *
   * <p>The resourceName is the dbIndex as a decimal string (e.g. "3").
   *
   * @param resourceName the slot's resourceName (returns {@code null} when {@code null})
   * @return the dbIndex (0-15); {@code null} means the resourceName is {@code null}
   * @throws NumberFormatException if the resourceName is a non-numeric string (contract violation)
   */
  public static Integer parseDatabase(String resourceName) {
    if (resourceName == null) {
      return null;
    }
    return Integer.parseInt(resourceName);
  }
}
