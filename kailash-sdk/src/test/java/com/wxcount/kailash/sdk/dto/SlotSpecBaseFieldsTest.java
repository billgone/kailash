/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonTypeName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotSpecBaseFieldsTest {

  @JsonTypeName("test")
  static final class TestSlotSpec extends SlotSpec {
    @Override
    public String category() {
      return "test";
    }

    @Override
    public String resourceName(String slotId) {
      return "test-" + slotId;
    }
  }

  private static JsonMapper mapper() {
    return JsonMapper.builder().registerSubtypes(TestSlotSpec.class).build();
  }

  @Test
  void baseFields_roundTrip() {
    TestSlotSpec spec = new TestSlotSpec();
    spec.setRequestedCredentials(new SlotCredentials("u-abc", "p-xyz", null));
    spec.setPrecreateResource(Boolean.FALSE);
    spec.setTimeoutSeconds(3600);
    spec.setCallerApp("qc-e2e");
    spec.setCallerRun("20260905-123");

    String json = mapper().writeValueAsString(spec);
    assertTrue(json.contains("\"category\":\"test\""), json);
    assertTrue(json.contains("\"requestedCredentials\""), json);
    assertTrue(json.contains("\"precreateResource\":false"), json);
    assertTrue(json.contains("\"timeoutSeconds\":3600"), json);
    assertTrue(json.contains("\"callerApp\":\"qc-e2e\""), json);
    assertTrue(json.contains("\"callerRun\":\"20260905-123\""), json);

    SlotSpec back = mapper().readValue(json, SlotSpec.class);
    assertNotNull(back.requestedCredentials());
    assertEquals("u-abc", back.requestedCredentials().username());
    assertEquals("p-xyz", back.requestedCredentials().password());
    assertFalse(back.precreateResource());
    assertEquals(3600, back.timeoutSeconds());
    assertEquals("qc-e2e", back.callerApp());
    assertEquals("20260905-123", back.callerRun());
  }

  @Test
  void baseFields_absentWhenUnset_roundTrip() {
    TestSlotSpec spec = new TestSlotSpec();
    spec.setCallerApp("test-app");
    spec.setCallerRun("test-run");
    String json = mapper().writeValueAsString(spec);
    SlotSpec back = mapper().readValue(json, SlotSpec.class);
    assertNull(back.requestedCredentials());
    assertNull(back.precreateResource());
    assertNull(back.timeoutSeconds());
    assertEquals("test-app", back.callerApp());
    assertEquals("test-run", back.callerRun());
    assertEquals("test", back.category());
  }

  @Test
  void seed_defaultIsNull_whenSubclassDoesNotOverride() {

    assertNull(new TestSlotSpec().seed());
  }
}
