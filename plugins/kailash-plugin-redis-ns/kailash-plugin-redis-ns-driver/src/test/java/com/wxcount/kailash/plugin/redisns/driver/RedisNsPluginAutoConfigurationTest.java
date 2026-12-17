/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.redisns.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RedisNsPluginAutoConfigurationTest {

  @Test
  @SuppressWarnings("unchecked")
  void redisNsSlotDriver_missingSnapshotStore_throws() {
    RedisNsPluginAutoConfiguration config = new RedisNsPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(null);

    assertThatThrownBy(
            () ->
                config.redisNsSlotDriver(
                    catalog, new RedisNsPluginProperties(), snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SnapshotStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void redisNsSlotDriver_snapshotStorePresent_buildsDriver() {
    RedisNsPluginAutoConfiguration config = new RedisNsPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    RedisNsSlotDriver built =
        config.redisNsSlotDriver(catalog, new RedisNsPluginProperties(), snapshotStoreProvider);

    assertThat(built).isNotNull();
    assertThat(built.categoryId()).isEqualTo("redis-ns");
  }
}
