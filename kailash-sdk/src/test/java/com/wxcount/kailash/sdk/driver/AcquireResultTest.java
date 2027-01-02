/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SdkTestConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AcquireResultTest {

  @Test
  void canonicalConstructor_carriesConnection() {
    SlotCredentials creds = new SlotCredentials("ku_a1b2c3d4", "pass", null);
    ResourceConnection connection = new SdkTestConnection("postgresql", "h", 15432, "kailash");
    AcquireResult result = new AcquireResult(creds, "kg_ab12", connection);
    assertEquals(creds, result.credentials());
    assertEquals("kg_ab12", result.resourceName());
    assertEquals(connection, result.connection());
    assertEquals("sdk-test", result.connection().category());
    assertEquals("postgresql", result.connection().scheme());
  }

  @Test
  void twoArgConstructor_connectionNull() {

    SlotCredentials creds = new SlotCredentials("user", "pass", null);
    AcquireResult result = new AcquireResult(creds, "kg_ab12");
    assertEquals(creds, result.credentials());
    assertEquals("kg_ab12", result.resourceName());
    assertNull(result.connection());
  }

  @Test
  void nullCredentials_allowed() {
    AcquireResult result = new AcquireResult(null, "db0");
    assertNull(result.credentials());
    assertEquals("db0", result.resourceName());
  }

  @Test
  void withPoolIdentity_returnsCopyAndKeepsOriginalUnchanged() {
    SlotCredentials creds = new SlotCredentials("user", "pass", null);
    ResourceConnection connection = new SdkTestConnection("postgresql", "h", 15432, "kailash");
    AcquireResult original = new AcquireResult(creds, "kg_ab12", connection);

    AcquireResult pooled = original.withPoolIdentity("pool-1", 7L, 3L);

    assertEquals(creds, pooled.credentials());
    assertEquals("kg_ab12", pooled.resourceName());
    assertEquals(connection, pooled.connection());
    assertEquals("pool-1", pooled.poolResourceId());
    assertEquals(7L, pooled.poolGeneration());
    assertEquals(3L, pooled.poolAttempt());
    assertNull(original.poolResourceId());
    assertNull(original.poolGeneration());
    assertNull(original.poolAttempt());
  }

  @Test
  void equality_sameValues() {
    AcquireResult a = new AcquireResult(null, "db0");
    AcquireResult b = new AcquireResult(null, "db0");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
