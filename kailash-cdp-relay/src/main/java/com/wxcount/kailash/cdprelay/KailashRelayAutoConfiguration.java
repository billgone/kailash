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
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.time.Duration;
import java.util.function.Function;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.web.socket.config.annotation.EnableWebSocket;

@AutoConfiguration
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "kailash.cdp-relay", name = "enabled", matchIfMissing = true)
@EnableConfigurationProperties(RelayProperties.class)
@EnableWebSocket
@ComponentScan("com.wxcount.kailash.cdprelay.endpoint")
public class KailashRelayAutoConfiguration {

  private static final Duration UPSTREAM_HTTP_TIMEOUT = Duration.ofSeconds(5);

  @Bean
  UpstreamJsonClient upstreamJsonClient() {
    return new UpstreamJsonClient(UPSTREAM_HTTP_TIMEOUT);
  }

  @Bean
  RelayManager relayManager(RelayProperties relayProperties) {
    return new RelayManager(relayProperties.getMaxConnectionsPerSlot());
  }

  @Bean
  GetTargetsFetcher getTargetsFetcher(RelayProperties relayProperties) {
    return new TransientGetTargetsFetcher(relayProperties.getMaxFrameSize().toBytes());
  }

  @Bean
  CdpTargetCatalog cdpTargetCatalog(UpstreamJsonClient upstreamJson, GetTargetsFetcher fetcher) {
    return new CdpTargetCatalog(upstreamJson, fetcher);
  }

  @Bean
  CdpWebSocketHandler cdpWebSocketHandler(
      UpstreamJsonClient upstreamJson, RelayManager relayManager, RelayProperties relayProperties) {
    return new CdpWebSocketHandler(
        upstreamJson, relayManager, relayProperties.getMaxFrameSize().toBytes());
  }

  @Bean
  CdpHandshakeInterceptor cdpHandshakeInterceptor(
      RelaySeams seams, CdpTargetCatalog targetCatalog, RelayManager relayManager) {
    return new CdpHandshakeInterceptor(seams, targetCatalog, relayManager);
  }

  @Bean
  RelayWebSocketConfig relayWebSocketConfig(
      CdpWebSocketHandler handler, CdpHandshakeInterceptor interceptor) {
    return new RelayWebSocketConfig(handler, interceptor);
  }

  @Bean
  RelayWsContainerBuffers relayWebSocketContainer(RelayProperties relayProperties) {
    return new RelayWsContainerBuffers((int) relayProperties.getMaxRequestSize().toBytes());
  }

  @Bean
  RelaySeams relaySeams(
      ObjectProvider<RelayAuthorizer> authorizerProvider,
      ObjectProvider<Function<String, CdpRelayHooks>> hooksResolverProvider) {
    return new RelaySeams(authorizerProvider, hooksResolverProvider);
  }
}
