/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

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
@EnableConfigurationProperties(HatchetPluginProperties.class)
public class HatchetPluginAutoConfiguration {

  @Bean(destroyMethod = "close")
  public HatchetInstanceClients hatchetInstanceClients() {
    return new HatchetInstanceClients();
  }

  @Bean(destroyMethod = "close")
  public HatchetSchedulerPartitionAssigner hatchetSchedulerPartitionAssigner() {
    return new HatchetSchedulerPartitionAssigner();
  }

  @Bean(destroyMethod = "close")
  public HatchetSnapshotSupport hatchetSnapshotSupport(
      HatchetInstanceClients instanceClients, ObjectProvider<SnapshotStore> snapshotStoreProvider) {
    SnapshotStore snapshotStore = snapshotStoreProvider.getIfAvailable();
    if (snapshotStore == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "SnapshotStore bean missing — hatchet plugin requires kailash-app's "
              + "FileSystemSnapshotStore (driver UT: construct the driver manually with an in-memory "
              + "SnapshotStore stub)");
    }
    return new HatchetSnapshotSupport(snapshotStore, instanceClients);
  }

  @Bean
  public HatchetSlotDriver hatchetSlotDriver(
      InstanceCatalog catalog,
      HatchetPluginProperties properties,
      HatchetInstanceClients instanceClients,
      HatchetSnapshotSupport snapshotSupport,
      HatchetSchedulerPartitionAssigner partitionAssigner) {
    return new HatchetSlotDriver(
        catalog, properties, instanceClients, snapshotSupport, partitionAssigner);
  }
}
