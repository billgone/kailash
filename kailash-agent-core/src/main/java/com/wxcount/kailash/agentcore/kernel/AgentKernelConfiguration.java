/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnBean({AgentStripeExecutor.class, AgentDriverRegistry.class, SnapshotStore.class})
public class AgentKernelConfiguration {

  @Bean
  @ConditionalOnMissingBean(AgentKernel.class)
  AgentKernel agentKernel(AgentStripeExecutor stripes, AgentDriverRegistry registry) {
    return new DefaultAgentKernel(stripes, registry);
  }
}
