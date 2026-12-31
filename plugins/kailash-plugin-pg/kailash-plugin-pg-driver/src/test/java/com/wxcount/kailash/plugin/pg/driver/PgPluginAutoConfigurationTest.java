/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.pg.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PgPluginAutoConfigurationTest {

  @Test
  @SuppressWarnings("unchecked")
  void pgSlotDriver_missingGroupStore_throws() {
    PgPluginAutoConfiguration config = new PgPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupMembership> membershipProvider = mock(ObjectProvider.class);
    when(membershipProvider.getIfAvailable()).thenReturn(null);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    assertThatThrownBy(
            () ->
                config.pgSlotDriver(
                    catalog,
                    new PgPluginProperties(),
                    membershipProvider,
                    snapshotStoreProvider,
                    new SimpleMeterRegistry()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("host-provided CredentialGroupMembership bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void pgSlotDriver_missingSnapshotStore_throws() {
    PgPluginAutoConfiguration config = new PgPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupMembership> membershipProvider = mock(ObjectProvider.class);
    when(membershipProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupMembership());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(null);

    assertThatThrownBy(
            () ->
                config.pgSlotDriver(
                    catalog,
                    new PgPluginProperties(),
                    membershipProvider,
                    snapshotStoreProvider,
                    new SimpleMeterRegistry()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SnapshotStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void pgSlotDriver_storesPresent_buildsDriver() {
    PgPluginAutoConfiguration config = new PgPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupMembership> membershipProvider = mock(ObjectProvider.class);
    when(membershipProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupMembership());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    PostgresSlotDriver built =
        config.pgSlotDriver(
            catalog,
            new PgPluginProperties(),
            membershipProvider,
            snapshotStoreProvider,
            new SimpleMeterRegistry());

    assertThat(built).isNotNull();
    assertThat(built.categoryId()).isEqualTo("postgresql");
  }
}
