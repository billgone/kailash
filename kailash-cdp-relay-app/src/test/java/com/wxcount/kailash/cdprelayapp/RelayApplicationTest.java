/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelayapp;

import com.wxcount.kailash.plugin.chrome.relay.ChromeCdpRewriter;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

class RelayApplicationTest {

  @Test
  void mainDelegatesToSpringApplication() {
    String[] args = {"--spring.main.web-application-type=none"};

    try (MockedStatic<SpringApplication> springApplication = mockStatic(SpringApplication.class)) {
      RelayApplication.main(args);

      springApplication.verify(() -> SpringApplication.run(RelayApplication.class, args));
    }
  }

  @Test
  void cdpRelayHooksResolverLoadsChromeHooks() {
    Function<String, CdpRelayHooks> resolver = new RelayApplication().cdpRelayHooksResolver();

    assertThat(resolver.apply("chrome")).isInstanceOf(ChromeCdpRewriter.class);
    assertThat(resolver.apply("unknown")).isNull();
  }
}
