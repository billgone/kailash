/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.relay;

import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CdpRelayHooksCatalog;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChromeCdpRelayHooksProviderTest {

  @Test
  void serviceLoaderFindsChromeHooks() {
    Map<String, CdpRelayHooks> byCategory = CdpRelayHooksCatalog.loadByCategory();
    assertThat(byCategory).containsKey("chrome");
    assertThat(byCategory.get("chrome")).isInstanceOf(ChromeCdpRewriter.class);
  }
}
