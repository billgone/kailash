/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.kailash.plugin.mysql.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MysqlSlotDriverLifecycleCoverageTest {

  @Test
  void restoreAndProbeBranchesAreCovered() {
    MysqlSnapshotManager snapshots = mock(MysqlSnapshotManager.class);
    MysqlProbe probe = mock(MysqlProbe.class);
    MysqlSlotDriver driver =
        new MysqlSlotDriver(
            mock(com.wxcount.kailash.sdk.spi.InstanceCatalog.class),
            mock(com.wxcount.kailash.sdk.slot.CredentialGroupMembership.class),
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            h -> mock(JdbcTemplate.class));
    ReflectionTestUtils.setField(driver, "snapshots", snapshots);
    ReflectionTestUtils.setField(driver, "probe", probe);
    ShellRequest shell = mock(ShellRequest.class);
    when(shell.slotId()).thenReturn("slot-restore");
    doThrow(new IllegalStateException("restore failed"))
        .doNothing()
        .when(snapshots)
        .restoreSameNamespace(shell, "ref");
    assertThatThrownBy(() -> driver.restoreSameNamespace(shell, "ref"))
        .isInstanceOf(IllegalStateException.class);
    driver.restoreSameNamespace(shell, "ref");
    doThrow(new IllegalStateException("cross failed"))
        .doNothing()
        .when(snapshots)
        .restoreCrossNamespace(shell, "ref");
    assertThatThrownBy(() -> driver.restoreCrossNamespace(shell, "ref"))
        .isInstanceOf(IllegalStateException.class);
    driver.restoreCrossNamespace(shell, "ref");
    SeedRequest seed = mock(SeedRequest.class);
    when(seed.slotId()).thenReturn("slot-seed");
    doThrow(new IllegalStateException("seed restore failed"))
        .doNothing()
        .when(snapshots)
        .restoreSameNamespace(seed, "ref");
    assertThatThrownBy(() -> driver.restoreSameNamespace(seed, "ref"))
        .isInstanceOf(IllegalStateException.class);
    driver.restoreSameNamespace(seed, "ref");
    driver.restoreCrossNamespace(seed, "ref");
    doThrow(new IllegalStateException("logs failed"))
        .when(probe)
        .probeLogs(any(), anyInt(), anyInt(), anyString());
    assertThatThrownBy(() -> driver.probeLogs(shell, 1, 10, ""))
        .isInstanceOf(IllegalStateException.class);
    driver.prepareInstance(null);
    Object reason =
        ReflectionTestUtils.invokeMethod(
            MysqlSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(reason).isEqualTo("unsupported_operation");
    Object unclassified =
        ReflectionTestUtils.invokeMethod(
            MysqlSlotDriver.class, "safeFailureReason", new IllegalStateException("other"));
    assertThat(unclassified).isEqualTo("unclassified");
  }
}
