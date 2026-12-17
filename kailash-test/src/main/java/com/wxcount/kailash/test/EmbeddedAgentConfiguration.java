/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentKernel;
import com.wxcount.kailash.agentcore.kernel.AgentSnapshotReconciler;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import com.wxcount.kailash.agentcore.kernel.DefaultAgentKernel;
import com.wxcount.kailash.agentcore.kernel.FileSystemSnapshotStore;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class EmbeddedAgentConfiguration {

  @Bean
  DynamicAgentInstanceCatalog dynamicAgentInstanceCatalog() {
    return new DynamicAgentInstanceCatalog();
  }

  @Bean
  AgentDriverRegistry agentDriverRegistry(List<SlotDriver> drivers) {
    return new AgentDriverRegistry(drivers);
  }

  @Bean
  FileSystemSnapshotStore snapshotStore(@Value("${agent.snapshot.dir:}") String snapshotDir) {
    AgentInstanceProperties.Snapshot snapshot = new AgentInstanceProperties.Snapshot();
    if (!snapshotDir.isBlank()) {
      snapshot.setDir(java.nio.file.Path.of(snapshotDir));
    }
    return new FileSystemSnapshotStore(snapshot.getDir(), snapshot.getMaxBytes());
  }

  @Bean
  AgentSnapshotReconciler agentSnapshotReconciler(FileSystemSnapshotStore snapshotStore) {
    return new AgentSnapshotReconciler(snapshotStore.dir());
  }

  @Bean
  AgentStripeExecutor agentStripeExecutor() {
    return new AgentStripeExecutor();
  }

  @Bean
  AgentKernel agentKernel(
      AgentStripeExecutor stripes,
      AgentDriverRegistry registry,
      AgentSnapshotReconciler reconciler) {

    stripes.onIdle(() -> reconciler.reconcilePendingIfIdle(() -> stripes.inflight() > 0));
    return new DefaultAgentKernel(stripes, registry);
  }
}
