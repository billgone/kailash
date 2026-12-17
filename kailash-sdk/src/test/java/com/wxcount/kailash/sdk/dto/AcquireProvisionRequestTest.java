/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AcquireProvisionRequestTest {

  @Test
  void acquireRequest_twoArgConstructor_defaultsFailFast() {
    AcquireRequest req = new AcquireRequest(null);
    assertNull(req.spec());
    assertEquals(WhenFull.FAIL_FAST, req.whenFull());
  }

  @Test
  void acquireRequest_fullConstructor() {
    AcquireRequest req = new AcquireRequest(null, null, WhenFull.WAIT);
    assertNull(req.spec());
    assertNull(req.snapshotId());
    assertEquals(WhenFull.WAIT, req.whenFull());
  }

  @Test
  void acquireRequest_specWhenFullConstructor_snapshotIdNull() {

    AcquireRequest req = new AcquireRequest(null, WhenFull.WAIT);
    assertNull(req.spec());
    assertNull(req.snapshotId());
    assertEquals(WhenFull.WAIT, req.whenFull());
  }

  @Test
  void acquireRequest_fourArgsConstructor_idempotencyKeyNull() {

    AcquireRequest req = new AcquireRequest(null, "snap-1", WhenFull.WAIT, "client-1");
    assertNull(req.spec());
    assertEquals("snap-1", req.snapshotId());
    assertEquals(WhenFull.WAIT, req.whenFull());
    assertEquals("client-1", req.clientId());
    assertNull(req.idempotencyKey());
  }

  @Test
  void provisionRequest_components() {
    ProvisionRequest req = new ProvisionRequest(null);
    assertNull(req.spec());
  }
}
