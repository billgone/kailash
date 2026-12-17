/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelayapp;

import com.wxcount.kailash.cdprelay.remote.RemoteRelayAutoConfiguration;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CdpRelayHooksCatalog;
import java.util.Map;
import java.util.function.Function;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@SpringBootApplication(scanBasePackages = "com.wxcount.kailash.cdprelayapp")
@Import(RemoteRelayAutoConfiguration.class)
@SuppressWarnings("PMD.UseUtilityClass")
public class RelayApplication {

  public static void main(String[] args) {
    SpringApplication.run(RelayApplication.class, args);
  }

  @Bean
  Function<String, CdpRelayHooks> cdpRelayHooksResolver() {
    Map<String, CdpRelayHooks> byCategory = CdpRelayHooksCatalog.loadByCategory();
    return byCategory::get;
  }
}
