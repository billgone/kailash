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
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.slot.VersionMatcher;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;

public final class DriverContractHarness {

  @FunctionalInterface
  public interface SlotAssertion {

    void accept(String slotId, AcquireResult outcome) throws Exception;
  }

  private final SlotDriver driver;
  private final InstanceCatalog catalog;
  private final InstanceHandle instance;
  private final DriverContractProfile profile;
  private final SpecModule specModule;
  private final IntFunction<SlotSpec> specFactory;
  private final IntFunction<SeedSpec> mutationSeed;
  private final IntFunction<SeedSpec> poisonSeed;
  private final SlotAssertion onProvisioned;
  private final SlotAssertion onRestored;
  private final SlotAssertion onDeprovisioned;

  private final Set<String> occupiedResourceNames = new HashSet<>();

  private DriverContractHarness(Builder builder) {
    this.driver = builder.driver;
    this.catalog = builder.catalog;
    this.instance = builder.instance;
    this.profile = builder.profile;
    this.specModule = builder.specModule;
    this.specFactory = builder.specFactory;
    this.mutationSeed = builder.mutationSeed;
    this.poisonSeed = builder.poisonSeed;
    this.onProvisioned = builder.onProvisioned;
    this.onRestored = builder.onRestored;
    this.onDeprovisioned = builder.onDeprovisioned;
  }

  public static Builder builder() {
    return new Builder();
  }

  public DriverContractReport run() {
    DriverContractReport report = new DriverContractReport();
    step1Metadata(report);
    step2PickResourceSlot(report);
    step3ProbeInstanceHealth(report);

    SlotSpec spec = specFactory.apply(1);
    String slotId = harnessSlotId();
    ShellRequest shellReq = shellRequestOf(slotId, spec);
    AcquireResult out;
    try {
      out = driver.acquire(shellReq);
      assertAcquireResult(out, report);
      report.step("step4 acquire ok: slotId=" + slotId + ", resource=" + out.resourceName());
    } catch (RuntimeException e) {
      report.failure("step4 acquire", "acquire failed: " + e, e);
      return report;
    }
    SeedRequest seedReq = seedRequestOf(shellReq, out);
    try {
      step5Provision(report, spec, seedReq, slotId, out);
    } catch (RuntimeException e) {
      report.failure("step5 provision", "provision failed: " + e, e);
    }
    step6Probes(report, shellReq, seedReq, slotId, out);
    String snapshotRef = step7Snapshot(report, shellReq, out);

    if (snapshotRef == null) {
      report.step("step8 skipped (snapshot unsupported per profile)");
      step9AcquireWithSnapshot(report, snapshotRef);
    } else {
      step8RestoreSamePair(report, spec, shellReq, seedReq, slotId, out, snapshotRef);
      step9AcquireWithSnapshot(report, snapshotRef);
    }

    step10DeprovisionIdempotent(report, shellReq, slotId, out);
    step11PoisonSeed(report);
    return report;
  }

  private void step1Metadata(DriverContractReport report) {
    try {
      String categoryId = driver.categoryId();
      if (categoryId == null || categoryId.isBlank()) {
        report.failure("step1 metadata", "categoryId() must not be blank", null);
        return;
      }
      if (instance != null && !categoryId.equals(instance.category())) {
        report.failure(
            "step1 metadata",
            "categoryId()=" + categoryId + " != instance.category()=" + instance.category(),
            null);
        return;
      }
      if (profile.instanceless() && driver.requiresInstances()) {
        report.failure(
            "step1 metadata", "profile.instanceless=true but requiresInstances()=true", null);
        return;
      }
      if (!profile.instanceless() && instance == null) {
        report.failure(
            "step1 metadata", "profile.instanceless=false but no instance provided", null);
        return;
      }
      List<String> versions = driver.supportedVersions();
      for (String pattern : versions) {
        if (pattern == null || pattern.isBlank()) {
          report.failure(
              "step1 metadata", "supportedVersions contains blank pattern: " + versions, null);
          return;
        }

        String probe =
            pattern.endsWith(".*") ? pattern.substring(0, pattern.length() - 1) + "0" : pattern;
        if (!VersionMatcher.matches(versions, probe)) {
          report.failure(
              "step1 metadata", "supportedVersions pattern not self-consistent: " + pattern, null);
          return;
        }
      }
      if (driver.maxCapacity() < 1) {
        report.failure(
            "step1 metadata", "maxCapacity() must be >= 1, got " + driver.maxCapacity(), null);
        return;
      }
      report.step(
          "step1 metadata ok: category="
              + categoryId
              + ", versions="
              + versions
              + ", maxCapacity="
              + driver.maxCapacity());
    } catch (RuntimeException e) {
      report.failure("step1 metadata", "metadata methods threw: " + e, e);
    }
  }

  private void step2PickResourceSlot(DriverContractReport report) {
    try {
      OptionalInt first = driver.pickResourceSlot(List.of());
      OptionalInt second = driver.pickResourceSlot(List.of());
      if (first.isPresent() != second.isPresent()
          || (first.isPresent() && first.getAsInt() != second.getAsInt())) {
        report.failure(
            "step2 pickResourceSlot",
            "pickResourceSlot not idempotent: " + first + " vs " + second,
            null);
        return;
      }

      OptionalInt third = driver.pickResourceSlot(List.of("0", "1"));
      if (third.isPresent() && (third.getAsInt() == 0 || third.getAsInt() == 1)) {
        report.failure(
            "step2 pickResourceSlot",
            "pickResourceSlot returned an occupied index " + third.getAsInt(),
            null);
        return;
      }
      report.step("step2 pickResourceSlot ok: " + first);
    } catch (RuntimeException e) {
      report.failure("step2 pickResourceSlot", "pickResourceSlot threw: " + e, e);
    }
  }

  private void step3ProbeInstanceHealth(DriverContractReport report) {
    if (profile.instanceless()) {
      report.step("step3 probeInstanceHealth skipped (instanceless)");
      return;
    }
    try {

      if (catalog.find(driver.categoryId(), instance.name()).isEmpty()) {
        report.failure(
            "step3 probeInstanceHealth",
            "catalog cannot resolve instance " + instance.name() + " (probe would throw ISE)",
            null);
        return;
      }
      InstanceHealth health = driver.probeInstanceHealth(instance);
      if (!health.up()) {
        report.failure("step3 probeInstanceHealth", "instance not up: " + health.detail(), null);
        return;
      }
      report.step("step3 probeInstanceHealth ok: " + health.detail());
    } catch (RuntimeException e) {
      report.failure("step3 probeInstanceHealth", "probeInstanceHealth threw: " + e, e);
    }
  }

  private void assertAcquireResult(AcquireResult out, DriverContractReport report) {
    if (out.resourceName() == null || out.resourceName().isBlank()) {
      report.failure(
          "step4 acquire", "AcquireResult.resourceName must be non-blank (final value)", null);
    }
    SlotCredentials credentials = out.credentials();
    if (credentials == null) {
      if (!profile.credentialsNullable()) {
        report.failure(
            "step4 acquire", "credentials null but profile.credentialsNullable=false", null);
      }
    } else {
      boolean hasUserPass = credentials.username() != null && credentials.password() != null;
      boolean hasToken = credentials.token() != null;
      if (hasUserPass == hasToken) {
        report.failure(
            "step4 acquire", "credentials must contain exactly one group: " + credentials, null);
      }
    }

  }

  private void step5Provision(
      DriverContractReport report,
      SlotSpec spec,
      SeedRequest seedReq,
      String slotId,
      AcquireResult out) {
    SeedPayload payload = specModule.toSeedPayload(spec);
    if (payload != null) {
      driver.provision(seedReq, payload);
      report.step("step5 provision (seed) ok");
      runHook(report, "step5 onProvisioned", onProvisioned, slotId, out);
    } else {
      report.step("step5 provision skipped (spec seed empty -> engine translates to null payload)");
    }

    driver.provision(seedReq, null);
    report.step("step5 provision (null payload) ok (no-op)");
  }

  private void step6Probes(
      DriverContractReport report,
      ShellRequest shellReq,
      SeedRequest seedReq,
      String slotId,
      AcquireResult out) {
    try {
      Slot slotView = slotViewOf(shellReq, out);
      ProbeResult.HealthProbe health = driver.probeHealth(slotView);
      if (health == null || health.healthDetail() == null) {
        report.failure("step6 probes", "probeHealth must return non-null result and detail", null);
        return;
      }
      ProbeResult.StatsProbe stats = driver.probeStats(slotView);
      if (stats == null) {
        report.failure("step6 probes", "probeStats must return non-null result", null);
        return;
      }

      if (stats.docCount() < 0) {
        report.failure(
            "step6 probes",
            "probeStats docCount negative on a healthy slot: " + stats.docCount(),
            null);
        return;
      }
      report.step(
          "step6 probeHealth/probeStats ok: "
              + health.healthDetail()
              + ", docCount="
              + stats.docCount());
    } catch (RuntimeException e) {
      report.failure("step6 probes", "probeHealth/probeStats threw: " + e, e);
      return;
    }
    try {
      switch (profile.logs()) {
        case UNSUPPORTED -> {
          try {
            driver.probeLogs(shellReq, 0, 10, null);
            report.failure(
                "step6 probes", "probeLogs must throw UOE per profile.logs=UNSUPPORTED", null);
          } catch (UnsupportedOperationException expected) {
            report.step("step6 probeLogs UOE ok (per profile)");
          }
        }
        case EMPTY_PAGE -> {
          ProbeResult.LogsProbe logs = driver.probeLogs(shellReq, 0, 10, null);
          if (logs == null
              || logs.total() != 0
              || logs.entries() == null
              || !logs.entries().isEmpty()) {
            report.failure(
                "step6 probes",
                "probeLogs must return an empty page per profile.logs=EMPTY_PAGE: " + logs,
                null);
            return;
          }
          report.step("step6 probeLogs empty page ok");
        }
        case PAGED -> {
          ProbeResult.LogsProbe logs = driver.probeLogs(shellReq, 0, 10, null);
          if (logs == null || logs.total() < 0 || logs.entries() == null) {
            report.failure("step6 probes", "probeLogs must return well-formed page: " + logs, null);
            return;
          }
          report.step("step6 probeLogs paged ok: total=" + logs.total());
        }
      }
    } catch (UnsupportedOperationException e) {
      report.failure("step6 probes", "probeLogs threw UOE but profile.logs=" + profile.logs(), e);
    } catch (RuntimeException e) {
      report.failure("step6 probes", "probeLogs threw: " + e, e);
    }
  }

  private String step7Snapshot(
      DriverContractReport report, ShellRequest shellReq, AcquireResult out) {
    ShellRequest materialized = materializedShellOf(shellReq, out);
    if (!profile.snapshot()) {
      try {
        driver.snapshot(materialized);
        report.failure(
            "step7 snapshot", "snapshot must throw UOE per profile.snapshot=false", null);
      } catch (UnsupportedOperationException expected) {
        report.step("step7 snapshot UOE ok (per profile)");
      } catch (RuntimeException e) {
        report.failure(
            "step7 snapshot", "snapshot threw non-UOE for unsupported category: " + e, e);
      }
      return null;
    }
    try {
      String ref = driver.snapshot(materialized);
      if (ref == null || ref.isBlank()) {
        report.failure("step7 snapshot", "snapshot ref must be non-blank", null);
        return null;
      }
      report.step("step7 snapshot ok: ref=" + ref);
      return ref;
    } catch (RuntimeException e) {
      report.failure("step7 snapshot", "snapshot threw: " + e, e);
      return null;
    }
  }

  private void step8RestoreSamePair(
      DriverContractReport report,
      SlotSpec spec,
      ShellRequest shellReq,
      SeedRequest seedReq,
      String slotId,
      AcquireResult out,
      String snapshotRef) {
    try {
      if (mutationSeed != null) {
        SeedPayload mutation = specModule.toSeedPayload(spec, mutationSeed.apply(1));
        if (mutation == null) {
          report.failure(
              "step8 restore",
              "mutationSeed translated to null payload (empty seed?) — nothing to mutate",
              null);
        } else {
          driver.provision(seedReq, mutation);
          report.step("step8 mutation applied (post-snapshot data change)");
        }
      }
      SequenceRecorder recorder = SequenceRecorder.wrap(driver);
      SlotDriver proxied = recorder.proxy();

      proxied.restoreSameNamespace(materializedShellOf(shellReq, out), snapshotRef);
      proxied.restoreSameNamespace(seedReq, snapshotRef);
      if (!recorder.callNamesForSlot(slotId).equals(TwoPhaseSequence.RESTORE_SAME_PAIR)) {
        report.failure(
            "step8 restore",
            "same-pair call sequence mismatch: " + recorder.callNamesForSlot(slotId),
            null);
        return;
      }
      report.step("step8 restoreSameNamespace pair ok (ordered)");
      runHook(report, "step8 onRestored", onRestored, slotId, out);
    } catch (RuntimeException e) {
      report.failure("step8 restore", "restore same pair threw: " + e, e);
    }
  }

  private void step9AcquireWithSnapshot(DriverContractReport report, String snapshotRef) {
    SlotSpec spec = specFactory.apply(2);
    String slotId = harnessSlotId();
    ShellRequest shellReq = shellRequestOf(slotId, spec);
    SeedPayload payload = specModule.toSeedPayload(spec);
    if (!profile.templateDistribution()) {
      try {
        driver.acquireWithSnapshot(shellReq, payload, snapshotRef);
        report.failure(
            "step9 distribution",
            "acquireWithSnapshot must throw UOE per profile.templateDistribution=false",
            null);
      } catch (UnsupportedOperationException expected) {
        report.step("step9 acquireWithSnapshot UOE ok (per profile)");
      } catch (RuntimeException e) {
        report.failure(
            "step9 distribution",
            "acquireWithSnapshot threw non-UOE for unsupported category: " + e,
            e);
      }
      return;
    }
    if (snapshotRef == null) {

      report.step("step9 distribution skipped (no snapshot ref — see step7 failure)");
      return;
    }
    try {
      SequenceRecorder recorder = SequenceRecorder.wrap(driver);
      AcquireResult out =
          SlotDrivers.acquireWithSnapshotComposition(
              recorder.proxy(), shellReq, payload, snapshotRef);
      List<String> expected =
          payload == null
              ? TwoPhaseSequence.ACQUIRE_WITH_SNAPSHOT_COMPOSITION.subList(0, 3)
              : TwoPhaseSequence.ACQUIRE_WITH_SNAPSHOT_COMPOSITION;
      if (!recorder.callNamesForSlot(slotId).equals(expected)) {
        report.failure(
            "step9 distribution",
            "composition call sequence mismatch: " + recorder.callNamesForSlot(slotId),
            null);
        return;
      }
      report.step(
          "step9 acquireWithSnapshot composition ok (ordered): resource=" + out.resourceName());
      runHook(report, "step9 onProvisioned", onProvisioned, slotId, out);
      deprovisionQuietly(report, "step9 cleanup", materializedShellOf(shellReq, out));
    } catch (RuntimeException e) {
      report.failure("step9 distribution", "acquireWithSnapshot composition threw: " + e, e);
    }
  }

  private void step10DeprovisionIdempotent(
      DriverContractReport report, ShellRequest shellReq, String slotId, AcquireResult out) {
    try {
      driver.deprovision(materializedShellOf(shellReq, out));
      report.step("step10 deprovision ok");
    } catch (RuntimeException e) {
      report.failure("step10 deprovision", "deprovision threw: " + e, e);
      return;
    }
    runHook(report, "step10 onDeprovisioned", onDeprovisioned, slotId, out);
    try {
      driver.deprovision(materializedShellOf(shellReq, out));
      report.step("step10 second deprovision ok (idempotent)");
    } catch (RuntimeException e) {
      report.failure(
          "step10 deprovision", "second deprovision must not throw (idempotency): " + e, e);
    }
  }

  private void step11PoisonSeed(DriverContractReport report) {
    if (poisonSeed == null) {
      report.step("step11 poison seed skipped (not configured)");
      return;
    }
    SlotSpec spec = specFactory.apply(3);
    String slotId = harnessSlotId();
    try {
      ShellRequest shellReq = shellRequestOf(slotId, spec);
      AcquireResult out = driver.acquire(shellReq);
      SeedPayload poison = specModule.toSeedPayload(spec, poisonSeed.apply(1));
      if (poison == null) {
        report.failure(
            "step11 poison",
            "poisonSeed translated to null payload (empty seed?) — failure leg never exercised",
            null);
        deprovisionQuietly(report, "step11 cleanup", materializedShellOf(shellReq, out));
        return;
      }
      try {
        driver.provision(seedRequestOf(shellReq, out), poison);
        report.failure("step11 poison", "provision with poison seed must fail (got success)", null);
      } catch (RuntimeException expected) {
        report.step(
            "step11 poison provision failed as expected: " + expected.getClass().getSimpleName());
      }

      driver.deprovision(materializedShellOf(shellReq, out));
      report.step("step11 abort-leg deprovision ok");
      runHook(report, "step11 onDeprovisioned", onDeprovisioned, slotId, out);
    } catch (RuntimeException e) {
      report.failure("step11 poison", "poison round threw unexpectedly: " + e, e);
    }
  }

  private ShellRequest shellRequestOf(String slotId, SlotSpec spec) {
    String resourceName = spec.resourceName(slotId);
    OptionalInt slotPos = driver.pickResourceSlot(occupiedResourceNames);
    if (slotPos.isPresent()) {
      resourceName = String.valueOf(slotPos.getAsInt());
    }
    occupiedResourceNames.add(resourceName);
    return new ShellRequest(slotId, resourceName, null, specModule.toShellSpec(spec), instance);
  }

  private static SeedRequest seedRequestOf(ShellRequest req, AcquireResult out) {
    return new SeedRequest(
        req.slotId(), out.resourceName(), out.credentials(), out.connection(), req.instance());
  }

  private static ShellRequest materializedShellOf(ShellRequest req, AcquireResult out) {
    return new ShellRequest(
        req.slotId(),
        out.resourceName(),
        out.credentials() == null ? null : out.credentials().username(),
        req.spec(),
        req.instance());
  }

  private Slot slotViewOf(ShellRequest shellReq, AcquireResult out) {
    return new Slot(
        shellReq.slotId(),
        driver.categoryId(),
        out.resourceName(),
        out.connection(),
        null,
        out.credentials(),
        SlotStatus.ALLOCATED,
        Instant.now().plusSeconds(600),
        null,
        null,
        false,
        shellReq.instance() == null
            ? null
            : shellReq.instance().toDescriptor(true, 0, driver.maxCapacity()));
  }

  private void runHook(
      DriverContractReport report,
      String step,
      SlotAssertion hook,
      String slotId,
      AcquireResult out) {
    if (hook == null) {
      return;
    }
    try {
      hook.accept(slotId, out);
      report.step(step + " ok");
    } catch (Exception e) {
      report.failure(
          step,
          "hook failed: " + e,
          e instanceof RuntimeException rte ? rte : new RuntimeException(e));
    }
  }

  private void deprovisionQuietly(DriverContractReport report, String step, ShellRequest req) {
    try {
      driver.deprovision(req);
      report.step(step + " deprovision ok");
    } catch (RuntimeException e) {
      report.failure(step, "cleanup deprovision threw (residue may remain): " + e, e);
    }
  }

  private static String harnessSlotId() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
  }

  public static final class Builder {

    private SlotDriver driver;
    private InstanceCatalog catalog;
    private InstanceHandle instance;
    private DriverContractProfile profile;
    private SpecModule specModule;
    private IntFunction<SlotSpec> specFactory;
    private IntFunction<SeedSpec> mutationSeed;
    private IntFunction<SeedSpec> poisonSeed;
    private SlotAssertion onProvisioned;
    private SlotAssertion onRestored;
    private SlotAssertion onDeprovisioned;

    private Builder() {}

    public Builder driver(SlotDriver value) {
      this.driver = value;
      return this;
    }

    public Builder catalog(InstanceCatalog value) {
      this.catalog = value;
      return this;
    }

    public Builder instance(InstanceHandle value) {
      this.instance = value;
      return this;
    }

    public Builder profile(DriverContractProfile value) {
      this.profile = value;
      return this;
    }

    public Builder specModule(SpecModule value) {
      this.specModule = value;
      return this;
    }

    public Builder specFactory(IntFunction<SlotSpec> value) {
      this.specFactory = value;
      return this;
    }

    public Builder mutationSeed(IntFunction<SeedSpec> value) {
      this.mutationSeed = value;
      return this;
    }

    public Builder poisonSeed(IntFunction<SeedSpec> value) {
      this.poisonSeed = value;
      return this;
    }

    public Builder onProvisioned(SlotAssertion value) {
      this.onProvisioned = value;
      return this;
    }

    public Builder onRestored(SlotAssertion value) {
      this.onRestored = value;
      return this;
    }

    public Builder onDeprovisioned(SlotAssertion value) {
      this.onDeprovisioned = value;
      return this;
    }

    public DriverContractHarness build() {
      Objects.requireNonNull(driver, "driver is required");
      Objects.requireNonNull(profile, "profile is required");
      Objects.requireNonNull(specModule, "specModule is required");
      Objects.requireNonNull(specFactory, "specFactory is required");
      if (!profile.instanceless()) {
        Objects.requireNonNull(instance, "instance is required unless profile.instanceless");
        Objects.requireNonNull(catalog, "catalog is required unless profile.instanceless");
      }
      if (!profile.snapshot() && profile.templateDistribution()) {
        throw new IllegalArgumentException(
            "contradictory profile: templateDistribution=true requires snapshot=true"
                + " (distribution consumes a snapshot ref)");
      }
      return new DriverContractHarness(this);
    }
  }
}
