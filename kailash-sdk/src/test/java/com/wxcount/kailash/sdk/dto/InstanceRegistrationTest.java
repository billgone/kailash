/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class InstanceRegistrationTest {

  @Test
  void recordComponents() {
    SlotCredentials admin = new SlotCredentials("admin", "secret", null);
    Map<String, String> attrs = Map.of("zone", "us-east");
    InstanceRegistration reg =
        new InstanceRegistration("18", "jdbc:pg://h:5432/db", null, admin, 10, attrs);
    assertEquals("18", reg.version());
    assertEquals("jdbc:pg://h:5432/db", reg.endpoint());
    assertNull(reg.managementUrl());
    assertEquals(admin, reg.adminCredentials());
    assertEquals(10, reg.capacity());
    assertEquals(attrs, reg.attributes());
  }

  @Test
  void nullOptionalFields() {
    InstanceRegistration reg =
        new InstanceRegistration(null, "redis://h:6379", null, null, 5, null);
    assertNull(reg.version());
    assertNull(reg.managementUrl());
    assertNull(reg.adminCredentials());
    assertNull(reg.attributes());
  }

  @Test
  void equality_sameValues() {
    InstanceRegistration a = new InstanceRegistration("8", "http://es:9200", null, null, 20, null);
    InstanceRegistration b = new InstanceRegistration("8", "http://es:9200", null, null, 20, null);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
