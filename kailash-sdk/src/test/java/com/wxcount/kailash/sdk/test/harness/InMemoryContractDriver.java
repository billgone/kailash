/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.test.harness;

import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryContractDriver implements SlotDriver {

  public static final String CATEGORY = "fake";

  public record FakeSeedPayload(List<String> statements) implements SeedPayload {}

  public static final class FakeSeedSpec extends SeedSpec {
    private final List<String> statements;

    public FakeSeedSpec(List<String> statements) {
      this.statements = statements == null ? List.of() : List.copyOf(statements);
    }

    @Override
    public String category() {
      return CATEGORY;
    }

    @Override
    public int seedEntryCount() {
      return statements.size();
    }

    @Override
    public boolean isEmpty() {
      return statements.isEmpty();
    }

    public List<String> statements() {
      return statements;
    }
  }

  public static final class FakeSlotSpec extends SlotSpec {
    private final FakeSeedSpec seed;

    public FakeSlotSpec(List<String> statements) {
      this.seed = new FakeSeedSpec(statements);
    }

    public FakeSlotSpec() {
      this(List.of());
    }

    @Override
    public String category() {
      return CATEGORY;
    }

    @Override
    public String resourceName(String slotId) {
      return "fake-pending-" + slotId;
    }

    @Override
    public FakeSeedSpec seed() {
      return seed;
    }
  }

  public static final class FakeSpecModule implements SpecModule {
    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return FakeSlotSpec.class;
    }

    @Override
    public Class<? extends SeedSpec> seedSpecType() {
      return FakeSeedSpec.class;
    }

    @Override
    public Class<? extends ResourceConnection> connectionType() {

      return null;
    }

    @Override
    public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

      return Map.of();
    }

    @Override
    public ShellSpec toShellSpec(SlotSpec spec) {
      return new ShellSpec(
          null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
    }

    @Override
    public SeedPayload toSeedPayload(SlotSpec spec) {
      return spec.seed() == null || spec.seed().isEmpty()
          ? null
          : new FakeSeedPayload(((FakeSeedSpec) spec.seed()).statements());
    }

    @Override
    public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
      return requestSeed == null || requestSeed.isEmpty()
          ? null
          : new FakeSeedPayload(((FakeSeedSpec) requestSeed).statements());
    }

    @Override
    public String description() {
      return "in-memory fake driver for harness self-test";
    }

    @Override
    public String usage() {
      return "self-test fixture only";
    }
  }

  private final boolean supportsSnapshot;
  private final boolean supportsTemplateDistribution;

  private final Map<String, List<String>> resources = new ConcurrentHashMap<>();

  private final Map<String, String> resourceUsers = new ConcurrentHashMap<>();

  private final Map<String, List<String>> snapshots = new ConcurrentHashMap<>();

  private final Map<String, List<String>> distributed = new ConcurrentHashMap<>();

  public InMemoryContractDriver(boolean supportsSnapshot, boolean supportsTemplateDistribution) {
    this.supportsSnapshot = supportsSnapshot;
    this.supportsTemplateDistribution = supportsTemplateDistribution;
  }

  public List<String> rowsOf(String slotId) {
    List<String> rows = resources.get(slotId);
    if (rows == null) {
      throw new IllegalStateException("no resource for slot " + slotId);
    }
    return List.copyOf(rows);
  }

  public boolean exists(String slotId) {
    return resources.containsKey(slotId);
  }

  @Override
  public String categoryId() {
    return CATEGORY;
  }

  @Override
  public List<String> supportedVersions() {
    return List.of("1.*");
  }

  @Override
  public boolean requiresInstances() {
    return false;
  }

  @Override
  public boolean requiresAdminCredentials() {
    return false;
  }

  @Override
  public int maxCapacity() {
    return 8;
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    return InstanceHealth.up("fake probe");
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    String user = "ku_" + req.slotId();
    resources.put(req.slotId(), new ArrayList<>());
    resourceUsers.put(req.slotId(), user);
    return new AcquireResult(
        new SlotCredentials(user, "pw-" + req.slotId(), null), "kg-" + req.slotId());
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    if (payload == null) {
      return;
    }
    if (!(payload instanceof FakeSeedPayload fake)) {
      throw new IllegalArgumentException(
          "unexpected payload type: " + payload.getClass().getName());
    }
    List<String> rows = resources.get(req.slotId());
    if (rows == null) {
      throw new IllegalStateException("shell not acquired for slot " + req.slotId());
    }
    for (String statement : fake.statements()) {
      if (statement.contains("poison")) {

        throw new IllegalStateException("poison statement reached: " + statement);
      }
      rows.add(statement);
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    resources.remove(req.slotId());
    resourceUsers.remove(req.slotId());
  }

  @Override
  public String snapshot(ShellRequest req) {
    if (!supportsSnapshot) {
      throw new UnsupportedOperationException("fake driver: snapshot disabled");
    }
    List<String> rows = resources.get(req.slotId());
    if (rows == null) {
      throw new IllegalStateException("shell not acquired for slot " + req.slotId());
    }
    String ref = "snap-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    snapshots.put(ref, List.copyOf(rows));
    return ref;
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    if (!supportsSnapshot) {
      throw new UnsupportedOperationException("fake driver: snapshot disabled");
    }
    List<String> baseline = snapshots.get(snapshotRef);
    if (baseline == null) {
      throw new IllegalStateException("no snapshot for ref " + snapshotRef);
    }
    List<String> rows = resources.get(req.slotId());
    if (rows == null) {
      throw new IllegalStateException("shell not acquired for slot " + req.slotId());
    }
    rows.clear();
    rows.addAll(baseline);
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {

  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    if (!supportsTemplateDistribution) {
      throw new UnsupportedOperationException("fake driver: template distribution disabled");
    }
    List<String> baseline = snapshots.get(snapshotRef);
    if (baseline == null) {
      throw new IllegalStateException("no snapshot for ref " + snapshotRef);
    }
    distributed.put(req.slotId(), new ArrayList<>(baseline));
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    if (!supportsTemplateDistribution) {
      throw new UnsupportedOperationException("fake driver: template distribution disabled");
    }

    List<String> baseline = distributed.remove(req.slotId());
    if (baseline != null) {
      List<String> rows = resources.get(req.slotId());
      if (rows == null) {
        throw new IllegalStateException("shell not acquired for slot " + req.slotId());
      }
      rows.addAll(baseline);
    }
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "green", Instant.now());
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    List<String> rows = resources.get(slot.slotId());
    long count = rows == null ? 0 : rows.size();
    return new ProbeResult.StatsProbe(
        slot.slotId(), count, String.valueOf(count), Map.of("fake", true));
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }
}
