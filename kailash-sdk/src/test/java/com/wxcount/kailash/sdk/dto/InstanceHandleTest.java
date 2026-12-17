/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstanceHandleTest {

  private static final SlotCredentials ADMIN = new SlotCredentials("kailash", "kailash", null);

  @Test
  void nullAttributes_normalizedToEmptyMap_equalsEmptyMapHandle() {
    InstanceHandle nullAttrs =
        new InstanceHandle("it-pg", "postgresql", "18", "jdbc:pg://h:5432/db", null, ADMIN, null);
    InstanceHandle emptyAttrs =
        new InstanceHandle(
            "it-pg", "postgresql", "18", "jdbc:pg://h:5432/db", null, ADMIN, Map.of());
    assertTrue(
        nullAttrs.equals(emptyAttrs),
        "null attributes must equal empty-map attributes after normalization (cache-key parity)");
    assertEquals(nullAttrs.hashCode(), emptyAttrs.hashCode());
    assertEquals(Map.of(), nullAttrs.attributes(), "accessor must never return null");
  }

  @Test
  void distinctPayloads_stillNotEqual() {
    InstanceHandle base =
        new InstanceHandle("it-pg", "postgresql", "18", "jdbc:pg://h:5432/db", null, ADMIN, null);
    InstanceHandle otherEndpoint =
        new InstanceHandle("it-pg", "postgresql", "18", "jdbc:pg://h2:5432/db", null, ADMIN, null);
    assertTrue(!base.equals(otherEndpoint), "endpoint change must produce a distinct cache key");
  }
}
