/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.kailash.cdprelay.core.RelayManager;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@AutoConfiguration
@ConditionalOnWebApplication
@EnableScheduling
@EnableConfigurationProperties(RelayRemoteProperties.class)
@ComponentScan("com.wxcount.kailash.cdprelay.remote")
public class RemoteRelayAutoConfiguration {

  @Bean
  DataplaneClient dataplaneClient(RelayRemoteProperties properties) {
    return new DataplaneClient(
        properties.getControlPlaneUrl(),
        properties.getControlPlaneToken(),
        properties.getControlPlaneUsername(),
        properties.getControlPlanePassword(),
        properties.getControlPlaneTimeout());
  }

  @Bean
  RemoteRelayAuthorizer remoteRelayAuthorizer(DataplaneClient dataplaneClient) {
    return new RemoteRelayAuthorizer(dataplaneClient);
  }

  @Bean
  RelayAlivePoller relayAlivePoller(RelayManager relayManager, DataplaneClient dataplaneClient) {
    return new RelayAlivePoller(relayManager, dataplaneClient);
  }

  @Bean
  RelayExpirySweeper relayExpirySweeper(RelayManager relayManager) {
    return new RelayExpirySweeper(relayManager);
  }

  @Bean
  FilterRegistrationBean<RelayCredentialFilter> relayCredentialFilterRegistration() {
    return new FilterRegistrationBean<>(new RelayCredentialFilter());
  }
}
