/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.rabbitmq.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RabbitmqPluginAutoConfigurationTest {

  @Test
  @SuppressWarnings("unchecked")
  void rabbitmqSlotDriver_missingGroupStore_throws() {
    RabbitmqPluginAutoConfiguration config = new RabbitmqPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupMembership> membershipProvider = mock(ObjectProvider.class);
    when(membershipProvider.getIfAvailable()).thenReturn(null);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    assertThatThrownBy(
            () ->
                config.rabbitmqSlotDriver(
                    catalog,
                    new RabbitmqPluginProperties(),
                    membershipProvider,
                    snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("host-provided CredentialGroupMembership bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void rabbitmqSlotDriver_missingSnapshotStore_throws() {
    RabbitmqPluginAutoConfiguration config = new RabbitmqPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupMembership> membershipProvider = mock(ObjectProvider.class);
    when(membershipProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupMembership());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(null);

    assertThatThrownBy(
            () ->
                config.rabbitmqSlotDriver(
                    catalog,
                    new RabbitmqPluginProperties(),
                    membershipProvider,
                    snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SnapshotStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void rabbitmqSlotDriver_storesPresent_buildsDriver() {
    RabbitmqPluginAutoConfiguration config = new RabbitmqPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupMembership> membershipProvider = mock(ObjectProvider.class);
    when(membershipProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupMembership());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    RabbitmqSlotDriver built =
        config.rabbitmqSlotDriver(
            catalog, new RabbitmqPluginProperties(), membershipProvider, snapshotStoreProvider);

    assertThat(built).isNotNull();
    assertThat(built.categoryId()).isEqualTo("rabbitmq");
  }
}
