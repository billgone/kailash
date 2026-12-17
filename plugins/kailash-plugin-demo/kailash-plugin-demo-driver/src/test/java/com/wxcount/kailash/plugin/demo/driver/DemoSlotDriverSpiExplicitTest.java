/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo.driver;

import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class DemoSlotDriverSpiExplicitTest {

  private static ShellRequest shell(String slotId, String resourceName) {
    return new ShellRequest(
        slotId, resourceName, null, new ShellSpec(null, null, null, null, null, null), null);
  }

  private static final SeedRequest SEED =
      new SeedRequest("slot-b", "demo-slot-b", null, null, null);

  @Test
  void restoreCrossNamespace_delegatesToSameNamespace_noThrow() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    String ref = driver.snapshot(shell("slot-a", "demo-slot-a"));
    assertThat(ref).isNotBlank();

    assertThatCode(() -> driver.restoreCrossNamespace(shell("slot-b", "demo-slot-b"), ref))
        .doesNotThrowAnyException();
    assertThatCode(() -> driver.restoreCrossNamespace(SEED, ref)).doesNotThrowAnyException();
  }

  @Test
  void acquireWithSnapshot_compositionRunsInMemory() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    String ref = driver.snapshot(shell("slot-a", "demo-slot-a"));

    AcquireResult out = driver.acquireWithSnapshot(shell("slot-b", "demo-slot-b"), null, ref);

    assertThat(out).isNotNull();
    assertThat(out.resourceName()).isEqualTo("demo-slot-b");
  }

  @Test
  void probeLogs_returnsEmptyPage() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    ProbeResult.LogsProbe logs = driver.probeLogs(shell("slot-a", "demo-slot-a"), 0, 10, null);
    assertThat(logs.slotId()).isEqualTo("slot-a");
    assertThat(logs.total()).isEqualTo(0L);
    assertThat(logs.entries()).isEmpty();
  }
}
