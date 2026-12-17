/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.hatchet.sdk.HatchetClient;
import com.wxcount.kailash.plugin.hatchet.HatchetConnection;
import com.wxcount.kailash.plugin.hatchet.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HatchetSlotDriverSpiExplicitTest {

  private static final String INSTANCE_NAME = "ut-hatchet";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "hatchet",
          null,
          "http://ut:17077",
          "http://ut:18888",
          new SlotCredentials("admin", "adminpass", null),
          Map.of());

  private static final ShellRequest SHELL =
      new ShellRequest(
          "slot-1",
          "kg-abcdef01-x",
          null,
          new ShellSpec(null, null, null, null, null, null),
          INSTANCE_HANDLE);

  private static final SeedRequest SEED =
      new SeedRequest(
          "slot-1",
          "kg-abcdef01-x",
          new SlotCredentials("u", "p", null),
          new HatchetConnection(null, "ut", 17077, null),
          INSTANCE_HANDLE);

  private static HatchetSlotDriver newDriver() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("hatchet", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    HatchetSnapshotSupport.SlotSdkClientFactory slotClientFactory =
        mock(HatchetSnapshotSupport.SlotSdkClientFactory.class);
    when(slotClientFactory.create(anyString(), anyString(), anyString()))
        .thenReturn(mock(HatchetClient.class));
    HatchetInstanceClients clients =
        new HatchetInstanceClients(
            h -> mock(HatchetAdminClient.class), h -> mock(HatchetAdminClient.class));
    return new HatchetSlotDriver(
        catalog,
        new HatchetPluginProperties(),
        clients,
        new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients, slotClientFactory),
        new HatchetSchedulerPartitionAssigner(h -> mock(DataSource.class)));
  }

  @Test
  void restoreCrossNamespace_shell_rejectedExplicitly() {
    assertThatThrownBy(() -> newDriver().restoreCrossNamespace(SHELL, "ref"))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("does not support snapshot template distribution");
  }

  @Test
  void restoreCrossNamespace_seed_rejectedExplicitly() {
    assertThatThrownBy(() -> newDriver().restoreCrossNamespace(SEED, "ref"))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("does not support snapshot template distribution");
  }

  @Test
  void acquireWithSnapshot_crossRejected_tearsDownShellThenRethrows() {
    HatchetSlotDriver spyDriver = spy(newDriver());
    doReturn(new AcquireResult(new SlotCredentials("u", "p", null), "kg-abcdef01-x"))
        .when(spyDriver)
        .acquire(any());
    doNothing().when(spyDriver).deprovision(any());

    assertThatThrownBy(() -> spyDriver.acquireWithSnapshot(SHELL, null, "ref"))
        .isInstanceOf(UnsupportedOperationException.class);
    ArgumentCaptor<ShellRequest> torn = ArgumentCaptor.forClass(ShellRequest.class);
    verify(spyDriver).deprovision(torn.capture());

    assertThat(torn.getValue().slotId()).isEqualTo("slot-1");
    assertThat(torn.getValue().resourceName()).isEqualTo("kg-abcdef01-x");
    assertThat(torn.getValue().slotUsername()).isEqualTo("u");
  }

  @Test
  void supportedVersions_empty_noVersionConcept() {
    assertThat(newDriver().supportedVersions()).isEmpty();
  }

  @Test
  void requiresInstances_true() {
    assertThat(newDriver().requiresInstances()).isTrue();
  }

  @Test
  void requiresAdminCredentials_true() {
    assertThat(newDriver().requiresAdminCredentials()).isTrue();
  }
}
