/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

class SlotDriversCompositionTest {

  private static class RecordingDriver implements SlotDriver {
    final List<String> calls = new ArrayList<>();
    ShellRequest deprovisioned;
    RuntimeException restoreFailure;
    RuntimeException acquireFailure;
    RuntimeException deprovisionFailure;

    @Override
    public String categoryId() {
      return "stub";
    }

    @Override
    public List<String> supportedVersions() {
      return List.of();
    }

    @Override
    public boolean requiresInstances() {
      return true;
    }

    @Override
    public boolean requiresAdminCredentials() {
      return true;
    }

    @Override
    public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
      return OptionalInt.empty();
    }

    @Override
    public com.wxcount.kailash.sdk.dto.InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      throw new UnsupportedOperationException();
    }

    @Override
    public int maxCapacity() {
      return 1;
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      calls.add("acquire");
      if (acquireFailure != null) {
        throw acquireFailure;
      }
      return new AcquireResult(new SlotCredentials("user", "pass", null), "res-1");
    }

    @Override
    public AcquireResult acquireWithSnapshot(
        ShellRequest req, SeedPayload payload, String snapshotRef) {
      return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      calls.add("provision");
    }

    @Override
    public String snapshot(ShellRequest req) {
      calls.add("snapshot");
      return null;
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      calls.add("restoreSameAdmin:" + snapshotRef);
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      calls.add("restoreSameSlot:" + snapshotRef);
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      calls.add("restoreCrossAdmin:" + snapshotRef);
      if (restoreFailure != null) {
        throw restoreFailure;
      }
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      calls.add("restoreCrossSlot:" + snapshotRef);
    }

    @Override
    public void deprovision(ShellRequest req) {
      calls.add("deprovision");
      deprovisioned = req;
      if (deprovisionFailure != null) {
        throw deprovisionFailure;
      }
    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      throw new UnsupportedOperationException();
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      throw new UnsupportedOperationException();
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void prepareInstance(InstanceHandle instance) {

    }
  }

  private static ShellRequest shellRequest() {
    return new ShellRequest("slot-1", "res-0", null, null, (InstanceHandle) null);
  }

  @Test
  void compositionAcquiresThenRestoresCross() {
    RecordingDriver driver = new RecordingDriver();
    AcquireResult out =
        SlotDrivers.acquireWithSnapshotComposition(driver, shellRequest(), null, "snap-ref-1");
    assertThat(out.resourceName()).isEqualTo("res-1");

    assertThat(driver.calls)
        .containsExactly("acquire", "restoreCrossAdmin:snap-ref-1", "restoreCrossSlot:snap-ref-1");
    assertThat(driver.calls).noneSatisfy(call -> assertThat(call).startsWith("restoreSame"));
  }

  @Test
  void restoreFailureDeprovisionsShellThenRethrows() {
    RecordingDriver driver = new RecordingDriver();
    driver.restoreFailure = new IllegalStateException("restore boom");
    assertThatThrownBy(
            () ->
                SlotDrivers.acquireWithSnapshotComposition(
                    driver, shellRequest(), null, "snap-ref-1"))
        .isSameAs(driver.restoreFailure);
    assertThat(driver.calls)
        .containsExactly("acquire", "restoreCrossAdmin:snap-ref-1", "deprovision");
    assertThat(driver.restoreFailure.getSuppressed()).isEmpty();
  }

  @Test
  void restoreFailurePreservesSharedGroupIdentityForDeprovision() {
    RecordingDriver driver = new RecordingDriver();
    driver.restoreFailure = new IllegalStateException("restore boom");
    ShellRequest request = new ShellRequest("slot-1", "res-0", null, null, null, null, null, 42L);

    assertThatThrownBy(
            () -> SlotDrivers.acquireWithSnapshotComposition(driver, request, null, "snap-ref-1"))
        .isSameAs(driver.restoreFailure);

    assertThat(driver.deprovisioned.credentialGroupId()).isEqualTo(42L);
    assertThat(driver.deprovisioned.resourceName()).isEqualTo("res-1");
    assertThat(driver.deprovisioned.slotUsername()).isEqualTo("user");
  }

  @Test
  void restoreAndDeprovisionFailuresRethrowOriginalWithSuppressedCleanup() {
    RecordingDriver driver = new RecordingDriver();
    driver.restoreFailure = new IllegalStateException("restore boom");
    driver.deprovisionFailure = new IllegalStateException("cleanup boom");

    Throwable thrown =
        catchThrowable(
            () ->
                SlotDrivers.acquireWithSnapshotComposition(
                    driver, shellRequest(), null, "snap-ref-1"));

    assertThat(thrown).isSameAs(driver.restoreFailure);
    assertThat(thrown.getSuppressed()).hasSize(2);
    assertThat(thrown.getSuppressed()[0]).isSameAs(driver.deprovisionFailure);
    AcquireCleanupFailure recovery = (AcquireCleanupFailure) thrown.getSuppressed()[1];
    assertThat(recovery.acquireResult().resourceName()).isEqualTo("res-1");
    assertThat(recovery.acquireResult().credentials().username()).isEqualTo("user");
    assertThat(driver.calls)
        .containsExactly("acquire", "restoreCrossAdmin:snap-ref-1", "deprovision");
  }

  @Test
  void restoreAndDeprovisionShareException_doesNotSuppressItself() {
    RecordingDriver driver = new RecordingDriver();
    IllegalStateException sharedFailure = new IllegalStateException("shared boom");
    driver.restoreFailure = sharedFailure;
    driver.deprovisionFailure = sharedFailure;

    Throwable thrown =
        catchThrowable(
            () ->
                SlotDrivers.acquireWithSnapshotComposition(
                    driver, shellRequest(), null, "snap-ref-1"));

    assertThat(thrown).isSameAs(sharedFailure);
    assertThat(thrown.getSuppressed()).hasSize(1);
    AcquireCleanupFailure recovery = (AcquireCleanupFailure) thrown.getSuppressed()[0];
    assertThat(recovery.acquireResult().resourceName()).isEqualTo("res-1");
    assertThat(driver.calls)
        .containsExactly("acquire", "restoreCrossAdmin:snap-ref-1", "deprovision");
  }

  @Test
  void shellRequestAfterAcquirePreservesCredentialGroupId() {
    ShellRequest request = new ShellRequest("slot-1", "res-0", null, null, null, null, null, 42L);
    AcquireResult out = new AcquireResult(new SlotCredentials("user", "pass", null), "res-1");

    ShellRequest materialized = SlotDrivers.shellRequestAfterAcquire(request, out);

    assertThat(materialized.credentialGroupId()).isEqualTo(42L);
    assertThat(materialized.resourceName()).isEqualTo("res-1");
    assertThat(materialized.slotUsername()).isEqualTo("user");
  }

  @Test
  void acquireFailureDoesNotDeprovision() {
    RecordingDriver driver = new RecordingDriver();
    driver.acquireFailure = new IllegalStateException("acquire boom");
    assertThatThrownBy(
            () ->
                SlotDrivers.acquireWithSnapshotComposition(
                    driver, shellRequest(), null, "snap-ref-1"))
        .isSameAs(driver.acquireFailure);
    assertThat(driver.calls).containsExactly("acquire");
  }

  @Test
  void seedPayloadPresent_provisionsAfterRestores() {
    RecordingDriver driver = new RecordingDriver();
    SeedPayload payload = new SeedPayload() {};
    AcquireResult out =
        SlotDrivers.acquireWithSnapshotComposition(driver, shellRequest(), payload, "snap-ref-1");
    assertThat(out.resourceName()).isEqualTo("res-1");

    assertThat(driver.calls)
        .containsExactly(
            "acquire", "restoreCrossAdmin:snap-ref-1", "restoreCrossSlot:snap-ref-1", "provision");
  }

  @Test
  void materializedRequestUsesWrittenBackResourceName() {

    RecordingDriver driver =
        new RecordingDriver() {
          @Override
          public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
            calls.add("restoreCrossAdmin:" + req.resourceName());
          }
        };
    ShellRequest req =
        new ShellRequest("slot-1", "placeholder-name", null, null, (InstanceHandle) null);
    AcquireResult out = SlotDrivers.acquireWithSnapshotComposition(driver, req, null, "ref-1");
    assertThat(out.resourceName()).isEqualTo("res-1");
    assertThat(driver.calls).contains("restoreCrossAdmin:res-1");
  }

  @Test
  void picksSmallestFreeSlot() {
    assertThat(SlotDrivers.pickResourceSlot(List.of("0", "1", "3"), 6))
        .isEqualTo(OptionalInt.of(2));
  }

  @Test
  void allTakenReturnsEmpty() {
    assertThat(SlotDrivers.pickResourceSlot(List.of("0", "1"), 2)).isEmpty();
  }

  @Test
  void nonNumericNameFailsFast() {

    assertThatThrownBy(() -> SlotDrivers.pickResourceSlot(List.of("kg-abc"), 4))
        .isInstanceOf(NumberFormatException.class);
  }
}
