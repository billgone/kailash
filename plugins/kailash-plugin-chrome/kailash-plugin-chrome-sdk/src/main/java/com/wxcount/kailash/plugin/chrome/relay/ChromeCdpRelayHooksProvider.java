/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.relay;

import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CdpRelayHooksProvider;

/**
 * CDP rewrite hooks registration for chrome (ServiceLoader carrier; stateless implementation,
 * shared singleton).
 */
public final class ChromeCdpRelayHooksProvider implements CdpRelayHooksProvider {

  private static final ChromeCdpRewriter HOOKS = new ChromeCdpRewriter();

  @Override
  public String category() {
    return "chrome";
  }

  @Override
  public CdpRelayHooks hooks() {
    return HOOKS;
  }
}
