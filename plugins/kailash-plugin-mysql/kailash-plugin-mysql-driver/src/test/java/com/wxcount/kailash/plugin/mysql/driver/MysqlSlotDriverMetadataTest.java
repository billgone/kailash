/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MysqlSlotDriverMetadataTest {

  private MysqlSlotDriver driver() {
    return new MysqlSlotDriver(
        org.mockito.Mockito.mock(InstanceCatalog.class),
        org.mockito.Mockito.mock(CredentialGroupMembership.class),
        new MysqlPluginProperties(),
        org.mockito.Mockito.mock(SnapshotStore.class));
  }

  @Test
  void supportedVersions_dualVersionLines() {
    assertThat(driver().supportedVersions()).containsExactly("8.*", "9.*");
  }

  @Test
  void requiresInstances_true() {
    assertThat(driver().requiresInstances()).isTrue();
  }

  @Test
  void requiresAdminCredentials_true() {
    assertThat(driver().requiresAdminCredentials()).isTrue();
  }

  @Test
  void maxCapacity_defaultsToFifty() {
    assertThat(driver().maxCapacity()).isEqualTo(50);
  }

  @Test
  void pickResourceSlot_empty_nonSlotted() {
    assertThat(driver().pickResourceSlot(List.of("kg-1", "kg-2"))).isEmpty();
  }
}
