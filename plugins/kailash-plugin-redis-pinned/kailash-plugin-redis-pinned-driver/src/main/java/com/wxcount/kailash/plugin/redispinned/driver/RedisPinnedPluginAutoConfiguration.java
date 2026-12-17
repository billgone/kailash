/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
@EnableConfigurationProperties(RedisPinnedPluginProperties.class)
public class RedisPinnedPluginAutoConfiguration {

  @Bean
  RedisPinnedSlotDriver redisPinnedSlotDriver(
      InstanceCatalog catalog,
      RedisPinnedPluginProperties properties,
      ObjectProvider<SnapshotStore> snapshotStoreProvider) {
    SnapshotStore snapshotStore = snapshotStoreProvider.getIfAvailable();
    if (snapshotStore == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "SnapshotStore bean missing — redis-pinned plugin requires kailash-app's "
              + "FileSystemSnapshotStore (driver UT: construct the driver manually with an"
              + " in-memory SnapshotStore stub)");
    }
    return new RedisPinnedSlotDriver(catalog, snapshotStore, properties);
  }
}
