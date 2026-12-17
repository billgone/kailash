/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SlotApiContractTest {

  @Test
  void slotApi_returnTypesMatchContract() throws NoSuchMethodException {

    Method acquire = SlotApi.class.getMethod("acquire", AcquireRequest.class);
    assertEquals(Slot.class, acquire.getReturnType(), "acquire should release");

    Method release = SlotApi.class.getMethod("release", String.class);
    assertEquals(void.class, release.getReturnType(), "release should return void");

    Method provision = SlotApi.class.getMethod("provision", String.class, ProvisionRequest.class);
    assertEquals(void.class, provision.getReturnType(), "provision should return void");

    Method snapshot =
        SlotApi.class.getMethod("snapshot", String.class, SnapshotCreateRequest.class);
    assertEquals(Snapshot.class, snapshot.getReturnType(), "snapshot should return Snapshot");

    assertEquals(
        false,
        methodExists(SlotApi.class, "deprovision", String.class),
        "deprovision method should have been removed (covered by release)");
  }

  private static boolean methodExists(Class<?> klass, String name, Class<?>... paramTypes) {
    try {
      klass.getMethod(name, paramTypes);
      return true;
    } catch (NoSuchMethodException e) {
      return false;
    }
  }

  @Test
  void snapshotApi_returnTypesMatchContract() throws NoSuchMethodException {

    Method restore = SnapshotApi.class.getMethod("restore", String.class);
    assertEquals(void.class, restore.getReturnType(), "restore should return void");
  }

  @Test
  void probeApi_returnTypesMatchContract() throws NoSuchMethodException {

    Method health = ProbeApi.class.getMethod("health", String.class);
    assertEquals(
        ProbeResult.HealthProbe.class,
        health.getReturnType(),
        "health should return ProbeResult.HealthProbe");

    Method logs =
        ProbeApi.class.getMethod("logs", String.class, int.class, int.class, String.class);
    assertEquals(
        ProbeResult.LogsProbe.class,
        logs.getReturnType(),
        "logs should return ProbeResult.LogsProbe");

    Method stats = ProbeApi.class.getMethod("stats", String.class);
    assertEquals(
        ProbeResult.StatsProbe.class,
        stats.getReturnType(),
        "stats should return ProbeResult.StatsProbe");
  }
}
