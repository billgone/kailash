/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CdpRelayHooksCatalog;
import java.util.Map;
import java.util.function.Function;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentRelayConfiguration {

  @Bean
  Function<String, CdpRelayHooks> cdpRelayHooksResolver() {
    Map<String, CdpRelayHooks> byCategory = CdpRelayHooksCatalog.loadByCategory();
    return byCategory::get;
  }
}
