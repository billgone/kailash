/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import com.wxcount.common.exception.InternalErrorException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CdpRelayHooksCatalogTest {

  private static final class StubHooks implements CdpRelayHooks {
    @Override
    public CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx) {
      return null;
    }

    @Override
    public EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx) {
      return null;
    }
  }

  private static CdpRelayHooksProvider provider(String category, CdpRelayHooks hooks) {
    return new CdpRelayHooksProvider() {
      @Override
      public String category() {
        return category;
      }

      @Override
      public CdpRelayHooks hooks() {
        return hooks;
      }
    };
  }

  @Test
  void emptyProvidersYieldEmptyMap() {
    assertThat(CdpRelayHooksCatalog.loadByCategory(List.of())).isEmpty();
  }

  @Test
  void collectsByCategory() {
    CdpRelayHooks chrome = new StubHooks();
    CdpRelayHooks other = new StubHooks();
    Map<String, CdpRelayHooks> byCategory =
        CdpRelayHooksCatalog.loadByCategory(
            List.of(provider("chrome", chrome), provider("other", other)));
    assertThat(byCategory).containsOnlyKeys("chrome", "other");
    assertThat(byCategory.get("chrome")).isSameAs(chrome);
    assertThat(byCategory.get("other")).isSameAs(other);
  }

  @Test
  void duplicateCategoryFailsFast() {
    assertThatThrownBy(
            () ->
                CdpRelayHooksCatalog.loadByCategory(
                    List.of(
                        provider("chrome", new StubHooks()), provider("chrome", new StubHooks()))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("chrome");
  }
}
