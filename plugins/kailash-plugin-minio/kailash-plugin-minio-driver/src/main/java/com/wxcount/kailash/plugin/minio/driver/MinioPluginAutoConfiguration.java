/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
@EnableConfigurationProperties(MinioPluginProperties.class)
public class MinioPluginAutoConfiguration {

  @Bean
  MinioSlotDriver minioSlotDriver(
      InstanceCatalog catalog,
      MinioPluginProperties properties,
      ObjectProvider<CredentialGroupMembership> groupMembershipProvider,
      ObjectProvider<SnapshotStore> snapshotStoreProvider) {
    CredentialGroupMembership membership = groupMembershipProvider.getIfAvailable();
    if (membership == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "host-provided CredentialGroupMembership bean missing — plugin requires app CredentialGroupFacade or standalone agent RemoteCredentialGroupMembership");
    }
    SnapshotStore snapshotStore = snapshotStoreProvider.getIfAvailable();
    if (snapshotStore == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "SnapshotStore bean missing — minio plugin requires kailash-app's "
              + "FileSystemSnapshotStore (driver UT: construct the driver manually with an in-memory "
              + "SnapshotStore stub)");
    }
    return new MinioSlotDriver(catalog, membership, properties, snapshotStore);
  }
}
