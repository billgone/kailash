/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class CdpRelayHooksDefaultTest {

  private final CdpRelayHooks hooks =
      new CdpRelayHooks() {
        @Override
        public CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx) {
          return null;
        }

        @Override
        public EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx) {
          return null;
        }
      };

  @Test
  void onConnect_defaultDoesNotThrow() {
    assertDoesNotThrow(() -> hooks.onConnect(null));
  }

  @Test
  void onClose_defaultDoesNotThrow() {
    assertDoesNotThrow(() -> hooks.onClose(null));
  }
}
