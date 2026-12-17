/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WhenFullTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void values_countIs2() {
    assertEquals(2, WhenFull.values().length);
  }

  @Test
  void valueOf_roundTrip() {
    for (WhenFull w : WhenFull.values()) {
      assertEquals(w, WhenFull.valueOf(w.name()));
    }
  }

  @Test
  void jsonValue_failFast() throws Exception {
    String json = mapper.writeValueAsString(WhenFull.FAIL_FAST);
    assertEquals("\"FAIL_FAST\"", json);
  }

  @Test
  void jsonValue_wait() throws Exception {
    String json = mapper.writeValueAsString(WhenFull.WAIT);
    assertEquals("\"WAIT\"", json);
  }

  @Test
  void deserialize_failFast() throws Exception {
    WhenFull back = mapper.readValue("\"FAIL_FAST\"", WhenFull.class);
    assertEquals(WhenFull.FAIL_FAST, back);
  }

  @Test
  void deserialize_wait() throws Exception {
    WhenFull back = mapper.readValue("\"WAIT\"", WhenFull.class);
    assertEquals(WhenFull.WAIT, back);
  }
}
