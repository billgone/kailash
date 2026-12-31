/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.kailash.agentcore.kernel.RemoteCredentialGroupMembership;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentCredentialGroupConfiguration {

  @Bean
  CredentialGroupMembership credentialGroupMembership(
      JsonRpcClient client, PrometheusMeterRegistry registry) {
    return new RemoteCredentialGroupMembership(client, registry);
  }
}
