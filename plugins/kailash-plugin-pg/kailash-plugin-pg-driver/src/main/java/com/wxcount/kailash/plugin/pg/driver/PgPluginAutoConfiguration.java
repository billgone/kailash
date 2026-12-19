/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
@EnableConfigurationProperties(PgPluginProperties.class)
public class PgPluginAutoConfiguration {

  @Bean
  PostgresSlotDriver pgSlotDriver(
      InstanceCatalog catalog,
      PgPluginProperties properties,
      ObjectProvider<CredentialGroupStore> groupStoreProvider,
      ObjectProvider<SnapshotStore> snapshotStoreProvider,
      MeterRegistry meterRegistry) {
    CredentialGroupStore groupStore = groupStoreProvider.getIfAvailable();
    if (groupStore == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "CredentialGroupStore bean missing — postgresql plugin requires kailash-app's "
              + "JpaCredentialGroupStore (driver UT: construct the driver manually with new "
              + "InMemoryCredentialGroupStore())");
    }
    SnapshotStore snapshotStore = snapshotStoreProvider.getIfAvailable();
    if (snapshotStore == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "SnapshotStore bean missing — postgresql plugin requires kailash-app's "
              + "FileSystemSnapshotStore (driver UT: construct the driver manually with an in-memory "
              + "SnapshotStore stub)");
    }
    return new PostgresSlotDriver(catalog, groupStore, properties, snapshotStore, meterRegistry);
  }
}
