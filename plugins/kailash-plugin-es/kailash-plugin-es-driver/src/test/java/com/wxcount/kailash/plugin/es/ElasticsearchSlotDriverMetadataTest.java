/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.plugin.es.driver.ElasticsearchSlotDriver;
import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

class ElasticsearchSlotDriverMetadataTest {

  private ElasticsearchSlotDriver driver() {
    return new ElasticsearchSlotDriver(
        Mockito.mock(InstanceCatalog.class),
        Mockito.mock(CredentialGroupMembership.class),
        new EsPluginProperties(),
        Mockito.mock(SnapshotStore.class),
        h -> null,
        h -> null);
  }

  @Test
  void supportedVersions_singleNineLine() {
    assertThat(driver().supportedVersions()).containsExactly("9.*");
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
    assertThat(driver().pickResourceSlot(List.of("kg-1", "kg-2"))).isEqualTo(OptionalInt.empty());
  }
}
