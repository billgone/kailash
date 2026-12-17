/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.hatchet.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HatchetPluginAutoConfigurationTest {

  @Test
  @SuppressWarnings("unchecked")
  void hatchetSnapshotSupport_missingSnapshotStore_throws() {
    HatchetPluginAutoConfiguration config = new HatchetPluginAutoConfiguration();
    HatchetInstanceClients instanceClients = new HatchetInstanceClients();
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(null);

    assertThatThrownBy(() -> config.hatchetSnapshotSupport(instanceClients, snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SnapshotStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void hatchetSlotDriver_buildsDriver() {
    HatchetPluginAutoConfiguration config = new HatchetPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    HatchetInstanceClients instanceClients = config.hatchetInstanceClients();
    HatchetSchedulerPartitionAssigner partitionAssigner =
        config.hatchetSchedulerPartitionAssigner();
    HatchetSnapshotSupport snapshotSupport =
        config.hatchetSnapshotSupport(instanceClients, snapshotStoreProvider);
    HatchetSlotDriver built =
        config.hatchetSlotDriver(
            catalog,
            new HatchetPluginProperties(),
            instanceClients,
            snapshotSupport,
            partitionAssigner);

    assertThat(built).isNotNull();
    assertThat(built.categoryId()).isEqualTo("hatchet");

    snapshotSupport.close();
    instanceClients.close();
    partitionAssigner.close();
  }
}
