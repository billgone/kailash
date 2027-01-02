/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agentcore.contract.ProductVersion;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentSnapshotReconciler;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import com.wxcount.kailash.agentcore.kernel.FileSystemSnapshotStore;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "kailash.agent", name = "embedded", havingValue = "true")
public class EmbeddedAgentHostConfiguration {

  @Bean
  EmbeddedAgentConfig embeddedAgentConfig(
      Environment environment, EmbeddedAgentProperties properties) {
    return new EmbeddedAgentConfig(loadEmbeddedProperties(environment, properties));
  }

  @Bean
  LocalAgentInstanceCatalog localAgentInstanceCatalog(EmbeddedAgentConfig config) {
    return new LocalAgentInstanceCatalog(config.properties());
  }

  @Bean
  FileSystemSnapshotStore snapshotStore(EmbeddedAgentConfig config) {
    AgentInstanceProperties.Snapshot snapshot = config.properties().getSnapshot();
    return new FileSystemSnapshotStore(snapshot.getDir(), snapshot.getMaxBytes());
  }

  @Bean
  AgentSnapshotReconciler agentSnapshotReconciler(FileSystemSnapshotStore snapshotStore) {
    return new AgentSnapshotReconciler(snapshotStore.dir());
  }

  @Bean
  AgentDriverRegistry agentDriverRegistry(List<SlotDriver> drivers) {
    return new AgentDriverRegistry(drivers);
  }

  @Bean
  AgentStripeExecutor agentStripeExecutor(AgentSnapshotReconciler reconciler) {
    AgentStripeExecutor stripes = new AgentStripeExecutor();
    stripes.onIdle(() -> reconciler.reconcilePendingIfIdle(() -> stripes.inflight() > 0));
    return stripes;
  }

  @Bean
  EmbeddedAgentHost embeddedAgentHost(
      AgentRegistryFacade facade,
      EmbeddedAgentProperties properties,
      EmbeddedAgentConfig config,
      ProductVersion engineVersion,
      AgentDriverRegistry drivers,
      LocalAgentInstanceCatalog catalog,
      @Value("${kailash.plugin.pg.pool-size:8}") int pgPoolSize,
      @Value("${kailash.plugin.pg.worker-pool-size:8}") int pgWorkerPoolSize) {
    return new EmbeddedAgentHost(
        facade, properties, config, engineVersion, drivers, catalog, pgPoolSize, pgWorkerPoolSize);
  }

  static AgentInstanceProperties loadEmbeddedProperties(
      Environment environment, EmbeddedAgentProperties properties) {
    String path = properties.getEmbeddedConfig();
    if (path == null || path.isBlank()) {
      throw configError(
          "kailash.agent.embedded=true requires kailash.agent.embedded-config (path to the"
              + " embedded agent's agent.yml)");
    }
    FileSystemResource resource = new FileSystemResource(path);
    if (!resource.exists()) {
      throw configError("embedded agent config file not found: " + path);
    }
    List<PropertySource<?>> fileSources;
    try {
      fileSources = new YamlPropertySourceLoader().load("embedded-agent-config", resource);
    } catch (IllegalStateException e) {
      throw configError("embedded agent config file is not valid YAML: " + path + " — " + e);
    } catch (java.io.IOException e) {
      throw configError("embedded agent config file is not readable: " + path + " — " + e);
    }
    MutablePropertySources combined = new MutablePropertySources();
    fileSources.forEach(combined::addFirst);
    if (environment instanceof ConfigurableEnvironment configurable) {
      configurable.getPropertySources().stream().forEach(combined::addLast);
    }
    Binder binder =
        new Binder(
            ConfigurationPropertySources.from(combined),
            new PropertySourcesPlaceholdersResolver(combined));
    AgentInstanceProperties loaded =
        binder.bind("agent", Bindable.of(AgentInstanceProperties.class)).orElse(null);
    if (loaded == null || loaded.getInstances().isEmpty()) {
      throw configError(
          "embedded agent config declares no instances (agent.instances[] must declare at least"
              + " one): "
              + path);
    }
    loaded.validateSharedSections();
    return loaded;
  }

  private static InternalErrorException configError(String message) {
    return new InternalErrorException(SystemErrorCode.CONFIGURATION_ERROR, message);
  }

  record EmbeddedAgentConfig(AgentInstanceProperties properties) {}
}
