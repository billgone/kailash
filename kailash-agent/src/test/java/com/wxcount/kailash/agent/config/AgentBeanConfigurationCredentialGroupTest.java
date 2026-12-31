/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.kailash.agentcore.kernel.RemoteCredentialGroupMembership;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AgentBeanConfigurationCredentialGroupTest {

  @Test
  void credentialGroupMembership_isRemoteImplementation() {
    PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    try {
      CredentialGroupMembership membership =
          new AgentCredentialGroupConfiguration()
              .credentialGroupMembership(mock(JsonRpcClient.class), registry);

      assertThat(membership).isInstanceOf(RemoteCredentialGroupMembership.class);
    } finally {
      registry.close();
    }
  }
}
