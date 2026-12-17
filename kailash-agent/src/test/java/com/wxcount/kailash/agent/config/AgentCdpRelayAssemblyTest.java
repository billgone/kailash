/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.cdprelay.KailashRelayAutoConfiguration;
import com.wxcount.kailash.cdprelay.endpoint.CdpDiscoveryController;
import com.wxcount.kailash.cdprelay.endpoint.CdpHandshakeInterceptor;
import com.wxcount.kailash.cdprelay.endpoint.CdpWebSocketHandler;
import com.wxcount.kailash.cdprelay.remote.DataplaneClient;
import com.wxcount.kailash.cdprelay.remote.RelayAlivePoller;
import com.wxcount.kailash.cdprelay.remote.RelayExpirySweeper;
import com.wxcount.kailash.cdprelay.remote.RelayRemoteProperties;
import com.wxcount.kailash.cdprelay.remote.RemoteRelayAuthorizer;
import com.wxcount.kailash.cdprelay.remote.RemoteRelayAutoConfiguration;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.plugin.chrome.relay.ChromeCdpRewriter;
import java.nio.file.Path;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class AgentCdpRelayAssemblyTest {

  @Test
  @DisplayName("agent assembly: cdp-relay trio + remote authorizer + chrome hooks all present")
  void assemblesRelayRemoteAndHooks() {
    new WebApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                KailashRelayAutoConfiguration.class, RemoteRelayAutoConfiguration.class))
        .withUserConfiguration(AgentRelayConfiguration.class)
        .withPropertyValues(
            "kailash.cdp-relay.remote.control-plane-url=http://control-plane:18080",
            "kailash.cdp-relay.remote.control-plane-username=agent-user",
            "kailash.cdp-relay.remote.control-plane-password=agent-pass")
        .run(
            context -> {

              assertThat(context).hasSingleBean(CdpWebSocketHandler.class);
              assertThat(context).hasSingleBean(CdpHandshakeInterceptor.class);
              assertThat(context).hasSingleBean(CdpDiscoveryController.class);

              assertThat(context).hasSingleBean(DataplaneClient.class);
              assertThat(context).hasSingleBean(RemoteRelayAuthorizer.class);
              assertThat(context).hasSingleBean(RelayAlivePoller.class);
              assertThat(context).hasSingleBean(RelayExpirySweeper.class);

              assertThat(context)
                  .getBean(RelayAuthorizer.class)
                  .isInstanceOf(RemoteRelayAuthorizer.class);

              assertThat(context).hasBean("relayCredentialFilterRegistration");

              Object resolverBean = context.getBean("cdpRelayHooksResolver");
              assertThat(resolverBean).isInstanceOf(Function.class);
              Function<String, ?> resolver = (Function<String, ?>) resolverBean;
              assertThat(resolver.apply("chrome")).isInstanceOf(ChromeCdpRewriter.class);
              assertThat(resolver.apply("no-such-category")).isNull();
            });
  }

  @Test
  @DisplayName("remote config derived from agent.*: control-plane-url/username/password")
  void relayRemotePropertiesDerivedFromAgentProperties(@TempDir Path tempDir) {
    ConfigurableApplicationContext context =
        new SpringApplicationBuilder(RelayBindingProbe.class)
            .web(WebApplicationType.NONE)
            .run(
                "--agent.control-plane-url=http://cp-probe:18080",
                "--agent.username=agent-u",
                "--agent.password=agent-pw",
                "--agent.snapshot.dir=" + tempDir.resolve("snapshots"),
                "--agent.instances[0].name=i1",
                "--agent.instances[0].category=chrome",
                "--agent.instances[0].endpoint=i1:9222",
                "--agent.instances[0].capacity=1");
    try {
      RelayRemoteProperties relay = context.getBean(RelayRemoteProperties.class);
      assertThat(relay.getControlPlaneUrl()).isEqualTo("http://cp-probe:18080");
      assertThat(relay.getControlPlaneUsername()).isEqualTo("agent-u");
      assertThat(relay.getControlPlanePassword()).isEqualTo("agent-pw");

      AgentInstanceProperties agent = context.getBean(AgentInstanceProperties.class);
      assertThat(agent.getControlPlaneUrl()).isEqualTo("http://cp-probe:18080");
      assertThat(agent.getInstances()).hasSize(1);
    } finally {
      context.close();
    }
  }

  @Configuration
  @EnableConfigurationProperties({AgentInstanceProperties.class, RelayRemoteProperties.class})
  static class RelayBindingProbe {}
}
