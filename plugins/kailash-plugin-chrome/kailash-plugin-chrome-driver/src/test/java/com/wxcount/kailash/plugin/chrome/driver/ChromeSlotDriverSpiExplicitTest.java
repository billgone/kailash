/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.chrome.ChromeConnection;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.spy;

class ChromeSlotDriverSpiExplicitTest {

  private static final ShellRequest SHELL =
      new ShellRequest(
          "slot-1", "ctx-x", null, new ShellSpec(null, null, null, null, null, null), null);

  private static final SeedRequest SEED =
      new SeedRequest(
          "slot-1", "ctx-x", null, new ChromeConnection("http", "ut", 9222, "/p"), null);

  @Test
  void restoreSameNamespace_seed_rejectedExplicitly() {
    assertThatThrownBy(() -> newDriver().restoreSameNamespace(SEED, "ref"))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("do not support restore");
  }

  @Test
  void restoreCrossNamespace_shell_rejectedExplicitly() {
    assertThatThrownBy(() -> newDriver().restoreCrossNamespace(SHELL, "ref"))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("do not support snapshot template distribution");
  }

  @Test
  void restoreCrossNamespace_seed_rejectedExplicitly() {
    assertThatThrownBy(() -> newDriver().restoreCrossNamespace(SEED, "ref"))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("do not support snapshot template distribution");
  }

  @Test
  void acquireWithSnapshot_shellGuardFailsFast_beforeAnyNetwork() {

    assertThatThrownBy(() -> newDriver().acquireWithSnapshot(SHELL, null, "ref"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void acquireWithSnapshot_composesAcquireThenCrossSteps() {
    ChromeSlotDriver spyDriver = spy(newDriver());
    AcquireResult out = new AcquireResult(null, "ctx-x");
    doReturn(out).when(spyDriver).acquire(any());
    doNothing().when(spyDriver).restoreCrossNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreCrossNamespace(any(SeedRequest.class), anyString());

    AcquireResult result = spyDriver.acquireWithSnapshot(SHELL, null, "ref-1");

    assertThat(result).isSameAs(out);

    InOrder order = inOrder(spyDriver);
    order.verify(spyDriver).acquire(same(SHELL));
    order.verify(spyDriver).restoreCrossNamespace(any(ShellRequest.class), eq("ref-1"));
    order.verify(spyDriver).restoreCrossNamespace(any(SeedRequest.class), eq("ref-1"));
  }

  private static ChromeSlotDriver newDriver() {
    return new ChromeSlotDriver(null, new ChromePluginProperties(), null);
  }
}
