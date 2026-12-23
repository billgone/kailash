/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.demo.DemoConnection;
import com.wxcount.kailash.plugin.demo.DemoSeedPayload;
import com.wxcount.kailash.plugin.demo.DemoSlotSpec;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.InstanceTcpProbe;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class DemoSlotDriver implements SlotDriver {

  private final DemoPluginProperties properties;

  private final Map<String, List<String>> slotData = new ConcurrentHashMap<>();

  private final Map<String, List<String>> snapshots = new ConcurrentHashMap<>();

  public DemoSlotDriver(DemoPluginProperties properties) {
    this.properties = properties;
  }

  @Override
  public String categoryId() {
    return "demo";
  }

  @Override
  public int maxCapacity() {
    return 1;
  }

  @Override
  public boolean requiresInstances() {
    return properties.isInstanceMode();
  }

  @Override
  public boolean requiresAdminCredentials() {
    return false;
  }

  @Override
  public List<String> supportedVersions() {
    return List.of();
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    InstanceHealth tcp = InstanceTcpProbe.probe(instance.endpoint(), 2000);
    if (!tcp.up()) {
      log.warn(
          "[demo-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          tcp.detail());
    }
    return tcp;
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    if (spec.requestedCredentials() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "demo driver does not support credential groups (requestedCredentials); supported by"
              + " the minio, postgresql, elasticsearch, mysql and rabbitmq drivers");
    }
    if (spec.precreateResource() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "demo driver does not support precreateResource override (purely in-memory state, no"
              + " resource entity to create)");
    }
    slotData.put(req.slotId(), new ArrayList<>());

    return new AcquireResult(null, req.resourceName(), new DemoConnection());
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    if (!(payload instanceof DemoSeedPayload demoSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be DemoSeedPayload for demo, got: " + payload.getClass().getName());
    }
    slotData.computeIfAbsent(req.slotId(), k -> new ArrayList<>()).addAll(demoSeed.entries());
  }

  @Override
  public void deprovision(ShellRequest req) {
    slotData.computeIfPresent(
        req.slotId(),
        (k, v) -> {
          v.clear();
          return v;
        });
  }

  @Override
  public String snapshot(ShellRequest req) {
    String ref = "demo-snapshot-" + req.slotId();
    snapshots.put(ref, List.copyOf(slotData.getOrDefault(req.slotId(), List.of())));
    return ref;
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    List<String> data = snapshots.get(snapshotRef);
    if (data == null) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "snapshot does not exist: " + snapshotRef);
    }
    slotData.put(req.slotId(), new ArrayList<>(data));
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {

  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "UP", Instant.now());
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long count = slotData.getOrDefault(slot.slotId(), List.of()).size();
    return new ProbeResult.StatsProbe(slot.slotId(), count, "0b", Map.of());
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }
}
