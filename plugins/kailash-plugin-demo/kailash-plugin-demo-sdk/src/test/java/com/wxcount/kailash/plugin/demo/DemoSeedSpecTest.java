/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoSeedSpecTest {

  @Test
  void category_isDemo() {
    assertEquals("demo", new DemoSeedSpec(List.of()).category());
  }

  @Test
  void nullEntries_normalizeToEmpty() {
    DemoSeedSpec spec = new DemoSeedSpec(null);
    assertTrue(spec.entries().isEmpty());
    assertTrue(spec.isEmpty());
  }

  @Test
  void nonEmptyEntries_isEmptyFalse() {
    DemoSeedSpec spec = new DemoSeedSpec(List.of("a"));
    assertEquals(List.of("a"), spec.entries());
    assertFalse(spec.isEmpty());
    assertEquals(1, spec.seedEntryCount());
  }

  @Test
  void nullElement_rejectedWithClearMessage() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class, () -> new DemoSeedSpec(Arrays.asList("a", null, "b")));
    assertEquals("entries must not contain null elements: index=1", ex.getMessage());
  }

  @Test
  void defensiveCopy_sourceMutationDoesNotLeak() {
    List<String> source = new ArrayList<>(List.of("a"));
    DemoSeedSpec spec = new DemoSeedSpec(source);

    source.add("b");

    assertEquals(List.of("a"), spec.entries());
  }

  @Test
  void deserializeNullElement_rejectedWithClearMessage() {

    ObjectMapper mapper = new ObjectMapper().rebuild().registerSubtypes(DemoSeedSpec.class).build();
    String json = "{\"category\":\"demo\",\"entries\":[\"a\",null]}";

    Exception ex = assertThrows(Exception.class, () -> mapper.readValue(json, SeedSpec.class));
    Throwable root = ex;
    while (root.getCause() != null) {
      root = root.getCause();
    }
    assertTrue(
        root instanceof BadRequestException
            && root.getMessage().contains("entries must not contain null elements: index=1"),
        "expected root cause BadRequestException with index-named message, got: " + ex);
  }
}
