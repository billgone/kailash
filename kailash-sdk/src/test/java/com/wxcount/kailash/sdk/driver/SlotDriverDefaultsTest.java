/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotDriverDefaultsTest {

  private static final String STUB_CATEGORY = "stub-defaults";

  private static class BareDriver implements SlotDriver {

    @Override
    public String categoryId() {
      return STUB_CATEGORY;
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
    public int maxCapacity() {
      return 1;
    }

    @Override
    public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
      return OptionalInt.empty();
    }

    @Override
    public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      throw new UnsupportedOperationException();
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      throw new UnsupportedOperationException();
    }

    @Override
    public AcquireResult acquireWithSnapshot(
        ShellRequest req, SeedPayload payload, String snapshotRef) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void deprovision(ShellRequest req) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String snapshot(ShellRequest req) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException();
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

  @Test
  void defaultReconcileThrowsInternalErrorWithCategoryName() {
    BareDriver driver = new BareDriver();
    InstanceHandle instance =
        new InstanceHandle("i-1", STUB_CATEGORY, null, "ep", null, null, null);
    assertThatThrownBy(() -> driver.reconcile(instance, List.of()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(STUB_CATEGORY);
  }

  @Test
  void supportsAgentDefaultsToTrue() {
    assertThat(new BareDriver().supportsAgent()).isTrue();
  }

  @Test
  void validateInstanceDeclarationDefaultIsNoOp() {
    BareDriver driver = new BareDriver();
    InstanceHandle instance =
        new InstanceHandle("i-1", STUB_CATEGORY, null, "ep", null, null, null);
    driver.validateInstanceDeclaration(instance);
  }

  @Test
  void validateInstanceDeclarationDefaultRejectsNull() {
    assertThatThrownBy(() -> new BareDriver().validateInstanceDeclaration(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("instance must not be null");
  }
}
