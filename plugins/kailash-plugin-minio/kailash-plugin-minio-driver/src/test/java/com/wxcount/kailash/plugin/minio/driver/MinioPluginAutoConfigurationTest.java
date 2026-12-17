/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.minio.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MinioPluginAutoConfigurationTest {

  @Test
  @SuppressWarnings("unchecked")
  void minioSlotDriver_missingGroupStore_throws() {
    MinioPluginAutoConfiguration config = new MinioPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupStore> groupStoreProvider = mock(ObjectProvider.class);
    when(groupStoreProvider.getIfAvailable()).thenReturn(null);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    assertThatThrownBy(
            () ->
                config.minioSlotDriver(
                    catalog,
                    new MinioPluginProperties(),
                    groupStoreProvider,
                    snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("CredentialGroupStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void minioSlotDriver_missingSnapshotStore_throws() {
    MinioPluginAutoConfiguration config = new MinioPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupStore> groupStoreProvider = mock(ObjectProvider.class);
    when(groupStoreProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupStore());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(null);

    assertThatThrownBy(
            () ->
                config.minioSlotDriver(
                    catalog,
                    new MinioPluginProperties(),
                    groupStoreProvider,
                    snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SnapshotStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void minioSlotDriver_storesPresent_buildsDriver() {
    MinioPluginAutoConfiguration config = new MinioPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupStore> groupStoreProvider = mock(ObjectProvider.class);
    when(groupStoreProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupStore());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    MinioSlotDriver built =
        config.minioSlotDriver(
            catalog, new MinioPluginProperties(), groupStoreProvider, snapshotStoreProvider);

    assertThat(built).isNotNull();
    assertThat(built.categoryId()).isEqualTo("minio");
  }
}
