/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.common.json.Jackson;
import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.ijsonrpc.PingPolicy;
import com.wxcount.ijsonrpc.ReconnectPolicy;
import com.wxcount.kailash.agent.execute.AgentTokenClient;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentKernel;
import com.wxcount.kailash.agentcore.kernel.AgentMetricsSnapshotter;
import com.wxcount.kailash.agentcore.kernel.AgentOperationExecutor;
import com.wxcount.kailash.agentcore.kernel.AgentSnapshotReconciler;
import com.wxcount.kailash.agentcore.kernel.AgentSpecModules;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import com.wxcount.kailash.agentcore.kernel.FileSystemSnapshotStore;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SpecModule;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Configuration
@EnableConfigurationProperties(AgentInstanceProperties.class)
public class AgentBeanConfiguration {

  static final int AGENT_MAX_MESSAGE_BYTES = JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES;

  @Bean
  AgentSpecModules agentSpecModules() {
    return new AgentSpecModules();
  }

  @Bean
  JsonMapperBuilderCustomizer agentSpecSubtypeRegistrar(AgentSpecModules specModules) {
    return builder -> {
      for (SpecModule module : specModules.data()) {
        builder.registerSubtypes(module.slotSpecType());
        builder.registerSubtypes(module.connectionType());
        Class<? extends SeedSpec> seedType = module.seedSpecType();
        if (seedType != null) {
          builder.registerSubtypes(seedType);
        }
        Class<? extends SeedPayload> payloadType = module.payloadType();
        if (payloadType != null) {
          builder.registerSubtypes(payloadType);
        }
      }
    };
  }

  @Bean
  LocalAgentInstanceCatalog localAgentInstanceCatalog(AgentInstanceProperties properties) {
    return new LocalAgentInstanceCatalog(properties);
  }

  @Bean
  SnapshotStore snapshotStore(AgentInstanceProperties properties) {
    return new FileSystemSnapshotStore(
        properties.getSnapshot().getDir(), properties.getSnapshot().getMaxBytes());
  }

  @Bean
  AgentDriverRegistry agentDriverRegistry(List<SlotDriver> driverBeans) {
    AgentDriverRegistry registry = new AgentDriverRegistry(driverBeans);
    log.info("[kailash-agent] drivers loaded: {}", registry.categories());
    return registry;
  }

  @Bean
  AgentStripeExecutor agentStripeExecutor() {
    return new AgentStripeExecutor();
  }

  @Bean
  AgentOperationExecutor agentOperationExecutor(
      LocalAgentInstanceCatalog catalog,
      AgentKernel kernel,
      AgentSpecModules specModules,
      SnapshotStore snapshotStore,
      ObjectMapper objectMapper,
      AgentStripeExecutor stripes) {
    return new AgentOperationExecutor(
        catalog,
        kernel,
        specModules,
        snapshotStore,
        objectMapper,
        stripes,
        AGENT_MAX_MESSAGE_BYTES);
  }

  @Bean
  AgentSnapshotReconciler agentSnapshotReconciler(AgentInstanceProperties properties) {
    return new AgentSnapshotReconciler(properties.getSnapshot().getDir());
  }

  @Bean(destroyMethod = "close")
  AgentMetricsSnapshotter agentMetricsSnapshotter(
      PrometheusMeterRegistry registry, ObjectMapper objectMapper) {
    return new AgentMetricsSnapshotter(registry.getPrometheusRegistry(), objectMapper);
  }

  @Bean
  JsonRpcDispatcher agentRpcDispatcher(
      AgentOperationExecutor executor,
      AgentSnapshotReconciler reconciler,
      AgentStripeExecutor stripes,
      AgentMetricsSnapshotter snapshotter) {
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);
    executor.registerReconcileHandler(dispatcher);
    reconciler.registerHandler(dispatcher, executor::busy);
    stripes.onIdle(() -> reconciler.reconcilePendingIfIdle(executor::busy));
    snapshotter.registerHandler(dispatcher);
    return dispatcher;
  }

  @Bean(destroyMethod = "shutdown")
  ExecutorService agentRpcDispatchExecutor(AgentInstanceProperties properties) {
    AtomicInteger threadIndex = new AtomicInteger();
    return Executors.newFixedThreadPool(
        properties.getMaxConcurrentOps(),
        r -> {
          Thread t = new Thread(r, "agent-rpc-dispatch-" + threadIndex.incrementAndGet());
          t.setDaemon(true);
          return t;
        });
  }

  @Bean(destroyMethod = "shutdown")
  JsonRpcClient agentJsonRpcClient(
      JsonRpcDispatcher dispatcher,
      ExecutorService agentRpcDispatchExecutor,
      ObjectMapper objectMapper,
      AgentInstanceProperties properties) {
    return new JsonRpcClient(
        new Jackson(objectMapper),
        dispatcher,
        agentRpcDispatchExecutor,
        new ReconnectPolicy(
            properties.getReconnectMinBackoff().toMillis(),
            properties.getReconnectMaxBackoff().toMillis()),
        new PingPolicy(
            properties.getPingInterval().toMillis(), properties.getPongTimeout().toMillis()),
        AGENT_MAX_MESSAGE_BYTES);
  }

  @Bean
  AgentTokenClient agentTokenClient(AgentInstanceProperties properties) {
    return new AgentTokenClient(
        properties.getControlPlaneUrl(),
        properties.getUsername(),
        properties.getPassword(),
        properties.getControlPlaneTimeout());
  }
}
