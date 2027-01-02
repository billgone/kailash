/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.contract.ProductVersion;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceDeclarationValidator;
import com.wxcount.kailash.agentcore.kernel.AgentInstancePreparation;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

@Slf4j
public final class EmbeddedAgentHost implements DisposableBean {

  private final AgentRegistryFacade facade;
  private final EmbeddedAgentProperties properties;
  private final EmbeddedAgentHostConfiguration.EmbeddedAgentConfig config;
  private final ProductVersion engineVersion;
  private final AgentDriverRegistry drivers;
  private final LocalAgentInstanceCatalog catalog;
  private final int pgPoolSize;
  private final int pgWorkerPoolSize;

  private ScheduledExecutorService scheduler;

  public EmbeddedAgentHost(
      AgentRegistryFacade facade,
      EmbeddedAgentProperties properties,
      EmbeddedAgentHostConfiguration.EmbeddedAgentConfig config,
      ProductVersion engineVersion,
      AgentDriverRegistry drivers,
      LocalAgentInstanceCatalog catalog,
      int pgPoolSize) {
    this(facade, properties, config, engineVersion, drivers, catalog, pgPoolSize, 4);
  }

  public EmbeddedAgentHost(
      AgentRegistryFacade facade,
      EmbeddedAgentProperties properties,
      EmbeddedAgentHostConfiguration.EmbeddedAgentConfig config,
      ProductVersion engineVersion,
      AgentDriverRegistry drivers,
      LocalAgentInstanceCatalog catalog,
      int pgPoolSize,
      int pgWorkerPoolSize) {
    this.facade = facade;
    this.properties = properties;
    this.config = config;
    this.engineVersion = engineVersion;
    this.drivers = drivers;
    this.catalog = catalog;
    this.pgPoolSize = pgPoolSize;
    this.pgWorkerPoolSize = pgWorkerPoolSize;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady(ApplicationReadyEvent event) {

    AgentInstanceDeclarationValidator.validateDeclarations(config.properties(), drivers, catalog);

    AgentInstancePreparation.prepareInstances(config.properties(), drivers, catalog);
    AgentMessages.RegisterRequest request = registerRequest();
    facade.registerEmbedded(request);
    startHealthLoop();
    log.info(
        "[embedded-agent] registered {} instance(s) under agentId={} at startup (embedded host"
            + " assembled from {}), health loop interval={}",
        request.instances().size(),
        properties.getEmbeddedId(),
        properties.getEmbeddedConfig(),
        config.properties().getHeartbeatInterval());
  }

  private AgentMessages.RegisterRequest registerRequest() {
    List<AgentMessages.RegisterRequest.AgentInstanceSpec> instances =
        config.properties().getInstances().stream()
            .map(
                instance ->
                    new AgentMessages.RegisterRequest.AgentInstanceSpec(
                        instance.getName(),
                        instance.getCategory(),
                        instance.getVersion(),
                        instance.getEndpoint(),
                        instance.getManagementUrl(),
                        instance.getCapacity(),
                        instance.getSite(),
                        instance.getWeight(),
                        supportedVersionsOf(instance.getCategory()),
                        capabilitiesOf(instance.getCategory()),
                        poolOf(instance),
                        instance.getPoolEndpoint(),
                        "postgresql".equals(instance.getCategory()) ? pgPoolSize : null,
                        "postgresql".equals(instance.getCategory()) ? pgWorkerPoolSize : null))
            .toList();
    return new AgentMessages.RegisterRequest(
        engineVersion.toString(),
        instances,
        new AgentMessages.RegisterRequest.PoolSwitches(
            new AgentMessages.RegisterRequest.LayerSwitch(
                config.properties().getPool().getEmpty().isEnabled()),
            new AgentMessages.RegisterRequest.LayerSwitch(
                config.properties().getPool().getInitialized().isEnabled())));
  }

  private List<String> capabilitiesOf(String category) {
    return drivers
        .tryGet(category)
        .map(driver -> driver.capabilities().stream().map(Enum::name).toList())
        .orElseGet(List::of);
  }

  private AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration poolOf(
      AgentInstanceProperties.Instance instance) {
    if (instance.getPool() == null) {
      return null;
    }
    return new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(
        instance.getPool().getCapacity(),
        instance.getPool().getWarmup().stream()
            .map(
                group ->
                    new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup(
                        group.getSchemaSuffix(), group.isCreateSchemaPrivilege(), group.getCount()))
            .toList());
  }

  private List<String> supportedVersionsOf(String category) {
    return drivers.tryGet(category).map(SlotDriver::supportedVersions).orElse(null);
  }

  private void startHealthLoop() {
    long periodMs = config.properties().getHeartbeatInterval().toMillis();
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            runnable -> {
              Thread thread = new Thread(runnable, "kailash-embedded-agent-health");
              thread.setDaemon(true);
              return thread;
            });
    scheduler.scheduleAtFixedRate(this::heartbeatOnce, periodMs, periodMs, TimeUnit.MILLISECONDS);
  }

  void heartbeatOnce() {
    try {
      List<AgentMessages.HeartbeatRequest.AgentInstanceHealth> reports =
          config.properties().getInstances().stream().map(this::probeInstance).toList();
      facade.heartbeatEmbedded(new AgentMessages.HeartbeatRequest(reports));
      if (log.isDebugEnabled()) {
        log.debug(
            "[embedded-agent] heartbeat applied, agentId={}, instances={}",
            properties.getEmbeddedId(),
            reports.size());
      }
    } catch (Exception e) {
      log.warn("[embedded-agent] heartbeat failed", e);
    }
  }

  private AgentMessages.HeartbeatRequest.AgentInstanceHealth probeInstance(
      AgentInstanceProperties.Instance instance) {
    Optional<SlotDriver> driver = drivers.tryGet(instance.getCategory());
    if (driver.isEmpty()) {
      return new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
          instance.getName(), instance.getCategory(), false, null, null, null);
    }
    try {
      InstanceHealth health =
          driver
              .get()
              .probeInstanceHealth(catalog.require(instance.getCategory(), instance.getName()));
      return new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
          instance.getName(),
          instance.getCategory(),
          health.up(),
          health.up() ? health.discoveredContexts() : null,
          health.gauges(),
          health.detail());
    } catch (Exception e) {
      log.warn(
          "[embedded-agent] instance probe failed: {}/{}",
          instance.getCategory(),
          instance.getName(),
          e);
      return new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
          instance.getName(), instance.getCategory(), false, null, null, null);
    }
  }

  @Override
  public void destroy() {
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
  }
}
