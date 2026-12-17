/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo.driver;

import com.wxcount.kailash.plugin.demo.DemoSeedPayload;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import java.net.ServerSocket;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DemoSlotDriverMetadataTest {

  @Test
  void maxCapacity_isOne() {
    assertThat(new DemoSlotDriver(new DemoPluginProperties()).maxCapacity()).isEqualTo(1);
  }

  @Test
  void requiresInstances_reflectsInstanceModeSwitch() {
    DemoPluginProperties off = new DemoPluginProperties();
    assertThat(new DemoSlotDriver(off).requiresInstances()).isFalse();
    DemoPluginProperties on = new DemoPluginProperties();
    on.setInstanceMode(true);
    assertThat(new DemoSlotDriver(on).requiresInstances()).isTrue();
  }

  @Test
  void requiresAdminCredentials_isFalse() {
    assertThat(new DemoSlotDriver(new DemoPluginProperties()).requiresAdminCredentials()).isFalse();
  }

  @Test
  void pickResourceSlot_isEmpty_nonSlotted() {
    assertThat(new DemoSlotDriver(new DemoPluginProperties()).pickResourceSlot(List.of("0", "1")))
        .isEmpty();
  }

  @Test
  void probeInstanceHealth_tcpProbeUpAndDown() throws Exception {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    try (ServerSocket socket = new ServerSocket(0)) {
      InstanceHandle up =
          new InstanceHandle(
              "demo-1",
              "demo",
              null,
              "http://localhost:" + socket.getLocalPort(),
              null,
              null,
              null);
      assertThat(driver.probeInstanceHealth(up).up()).isTrue();
    }
    InstanceHandle down =
        new InstanceHandle("demo-2", "demo", null, "http://localhost:1", null, null, null);
    assertThat(driver.probeInstanceHealth(down).up()).isFalse();
  }

  @Test
  void provision_repeatedOnSameSlotAccumulates() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    SeedRequest req = seed();
    driver.provision(req, new DemoSeedPayload(List.of("one")));
    driver.provision(req, new DemoSeedPayload(List.of("two")));
    assertThat(driver.probeStats(slot()).docCount()).isEqualTo(2L);
  }

  private static SeedRequest seed() {
    return new SeedRequest(
        "slot-a",
        "demo-slot-a",
        null,
        null,
        new InstanceHandle("demo-1", "demo", null, "demo://in-memory", null, null, null));
  }

  private static Slot slot() {
    return new Slot(
        "slot-a", "demo", "demo-slot-a", null, null, null, null, null, null, null, null, null);
  }
}
