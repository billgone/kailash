/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay;

import com.wxcount.kailash.cdprelay.core.RelayManager;
import com.wxcount.kailash.cdprelay.core.RelayProperties;
import com.wxcount.kailash.cdprelay.endpoint.CdpDiscoveryController;
import com.wxcount.kailash.cdprelay.endpoint.CdpHandshakeInterceptor;
import com.wxcount.kailash.cdprelay.endpoint.CdpTargetCatalog;
import com.wxcount.kailash.cdprelay.endpoint.CdpWebSocketHandler;
import com.wxcount.kailash.cdprelay.endpoint.GetTargetsFetcher;
import com.wxcount.kailash.cdprelay.endpoint.RelaySeams;
import com.wxcount.kailash.cdprelay.endpoint.RelayWebSocketConfig;
import com.wxcount.kailash.cdprelay.endpoint.RelayWsContainerBuffers;
import com.wxcount.kailash.cdprelay.endpoint.TransientGetTargetsFetcher;
import com.wxcount.kailash.cdprelay.endpoint.UpstreamJsonClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class KailashRelayAutoConfigurationTest {

  @Test
  void registersAllBeans() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(KailashRelayAutoConfiguration.class))
        .run(
            context -> {
              assertThat(context).hasSingleBean(RelayManager.class);
              assertThat(context).hasSingleBean(UpstreamJsonClient.class);
              assertThat(context).hasSingleBean(GetTargetsFetcher.class);
              assertThat(context)
                  .getBean(GetTargetsFetcher.class)
                  .isInstanceOf(TransientGetTargetsFetcher.class);
              assertThat(context).hasSingleBean(CdpTargetCatalog.class);
              assertThat(context).hasSingleBean(CdpWebSocketHandler.class);
              assertThat(context).hasSingleBean(CdpHandshakeInterceptor.class);
              assertThat(context).hasSingleBean(RelayWebSocketConfig.class);
              assertThat(context).hasSingleBean(RelayWsContainerBuffers.class);
              assertThat(context).hasSingleBean(RelaySeams.class);
              assertThat(context).hasSingleBean(RelayProperties.class);
              assertThat(context).hasSingleBean(CdpDiscoveryController.class);
            });
  }

  @Test
  void notLoadedInNonWebApplication() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(KailashRelayAutoConfiguration.class))
        .run(context -> assertThat(context).doesNotHaveBean(RelayManager.class));
  }

  @Test
  void loadsWithoutEngineOnClasspath() {
    new WebApplicationContextRunner()
        .withClassLoader(new FilteredClassLoader("com.wxcount.kailash.engine"))
        .withConfiguration(AutoConfigurations.of(KailashRelayAutoConfiguration.class))
        .run(context -> assertThat(context).hasSingleBean(RelayManager.class));
  }

  @Test
  void notLoadedWhenDisabled() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(KailashRelayAutoConfiguration.class))
        .withPropertyValues("kailash.cdp-relay.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean(RelayManager.class));
  }
}
