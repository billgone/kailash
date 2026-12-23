/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceDeclarationValidator;
import com.wxcount.kailash.agentcore.kernel.AgentInstancePreparation;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentOperationExecutor;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentConnectionRunner implements ApplicationRunner, DisposableBean {

  static final String AGENT_WS_PATH = "/api/internal/dataplane/agent-ws";

  static final String NOTIFY_REGISTER = "agent.register";

  static final String NOTIFY_HEARTBEAT = "agent.heartbeat";

  static final String NOTIFY_AGENT_RESULTS = "agent.results";

  private final AgentInstanceProperties properties;
  private final LocalAgentInstanceCatalog catalog;
  private final AgentDriverRegistry registry;
  private final AgentOperationExecutor executor;
  private final AgentTokenClient tokenClient;
  private final JsonRpcClient client;
  private final URI wsUri;

  private final AtomicBoolean connected = new AtomicBoolean();

  private final AtomicBoolean registered = new AtomicBoolean();

  private final AtomicInteger connectionsEstablished = new AtomicInteger();

  private ScheduledExecutorService scheduler;

  public AgentConnectionRunner(
      AgentInstanceProperties properties,
      LocalAgentInstanceCatalog catalog,
      AgentDriverRegistry registry,
      AgentOperationExecutor executor,
      AgentTokenClient tokenClient,
      JsonRpcClient client) {
    this.properties = properties;
    this.catalog = catalog;
    this.registry = registry;
    this.executor = executor;
    this.tokenClient = tokenClient;
    this.client = client;
    this.wsUri = deriveWsUri(properties.getControlPlaneUrl());

    executor.resultsSink(this::sendResults);
  }

  @Override
  public void run(ApplicationArguments args) {

    AgentInstanceDeclarationValidator.validateDeclarations(properties, registry, catalog);

    AgentInstancePreparation.prepareInstances(properties, registry, catalog);
    client.onAck(executor::handleAck);
    client.onConnected(this::onConnected);

    String authorization = tokenClient.authorizationHeader();
    client.connect(wsUri, authorization);
    startScheduler();
    log.info(
        "[kailash-agent] connection runner started: wsUri={}, heartbeatInterval={},"
            + " declaredInstances={}, builtinDrivers={}",
        wsUri,
        properties.getHeartbeatInterval(),
        catalog.size(),
        registry.categories());
  }

  void onConnected() {
    connected.set(true);
    connectionsEstablished.incrementAndGet();
    client.notify(NOTIFY_REGISTER, registerRequest());
    registered.set(true);
    reportUnconfirmedResults();
    log.info(
        "[kailash-agent] (re)connected, register re-sent, instances={}, connectionsEstablished={}",
        properties.getInstances().size(),
        connectionsEstablished.get());
  }

  private void reportUnconfirmedResults() {
    sendResults(executor.drainCompletedReports());
  }

  private void sendResults(List<AgentMessages.OpReport> reports) {
    if (reports.isEmpty()) {
      return;
    }
    if (reports.size() == 1) {
      client.notify(NOTIFY_AGENT_RESULTS, reports);
      log.info(
          "[kailash-agent] unconfirmed results submitted to send layer via agent.results, count={}, chunks={}",
          reports.size(),
          1);
      return;
    }
    List<AgentMessages.OpReport> chunk = new ArrayList<>();
    long emptyBytes = client.notifySize(NOTIFY_AGENT_RESULTS, List.of());
    long envelopeBytes = emptyBytes - 2;
    long chunkBytes = emptyBytes;
    int chunks = 0;
    for (AgentMessages.OpReport report : reports) {
      long itemBytes = client.notifySize(NOTIFY_AGENT_RESULTS, List.of(report)) - envelopeBytes - 2;
      long addedBytes = chunk.isEmpty() ? itemBytes : 1 + itemBytes;
      if (!chunk.isEmpty() && chunkBytes + addedBytes > client.maxMessageBytes()) {
        client.notify(NOTIFY_AGENT_RESULTS, List.copyOf(chunk));
        chunks++;
        chunk.clear();
        chunkBytes = emptyBytes;
        addedBytes = itemBytes;
      }
      chunk.add(report);
      chunkBytes += addedBytes;
    }
    if (!chunk.isEmpty()) {
      client.notify(NOTIFY_AGENT_RESULTS, List.copyOf(chunk));
      chunks++;
    }
    log.info(
        "[kailash-agent] unconfirmed results submitted to send layer via agent.results, count={}, chunks={}",
        reports.size(),
        chunks);
  }

  public ChannelHealth channelHealth() {
    return new ChannelHealth(connected.get(), registered.get(), connectionsEstablished.get());
  }

  public record ChannelHealth(boolean connected, boolean registered, int connectionsEstablished) {}

  void ensureConnection() {
    try {
      client.connect(wsUri, tokenClient.authorizationHeader());
    } catch (Exception e) {
      log.warn("[kailash-agent] connection ensure cycle failed, retry next tick", e);
    }
  }

  void heartbeatOnce() {
    try {
      List<AgentMessages.HeartbeatRequest.AgentInstanceHealth> reports =
          properties.getInstances().stream().map(this::probeInstance).toList();
      client.notify(NOTIFY_HEARTBEAT, new AgentMessages.HeartbeatRequest(reports));
      if (log.isDebugEnabled()) {
        log.debug("[kailash-agent] heartbeat sent, instances={}", reports.size());
      }
    } catch (Exception e) {
      log.warn("[kailash-agent] heartbeat failed", e);
    }
  }

  private AgentMessages.HeartbeatRequest.AgentInstanceHealth probeInstance(
      AgentInstanceProperties.Instance instance) {
    Optional<SlotDriver> driver = registry.tryGet(instance.getCategory());
    if (driver.isEmpty()) {
      return new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
          instance.getName(), instance.getCategory(), false, null, null, null);
    }
    InstanceHandle handle = catalog.require(instance.getCategory(), instance.getName());
    try {
      InstanceHealth health = driver.get().probeInstanceHealth(handle);
      return new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
          instance.getName(),
          instance.getCategory(),
          health.up(),
          health.up() ? health.discoveredContexts() : null,
          health.gauges(),
          health.detail());
    } catch (Exception e) {
      log.warn(
          "[kailash-agent] instance probe failed: {}/{}",
          instance.getCategory(),
          instance.getName(),
          e);
      return new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
          instance.getName(), instance.getCategory(), false, null, null, null);
    }
  }

  private AgentMessages.RegisterRequest registerRequest() {
    List<AgentMessages.RegisterRequest.AgentInstanceSpec> instances =
        properties.getInstances().stream()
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
                        supportedVersionsOf(instance.getCategory())))
            .toList();
    return new AgentMessages.RegisterRequest(instances);
  }

  private List<String> supportedVersionsOf(String category) {
    return registry.tryGet(category).map(SlotDriver::supportedVersions).orElse(null);
  }

  private static URI deriveWsUri(String controlPlaneUrl) {
    String url = controlPlaneUrl == null ? "" : controlPlaneUrl.trim();
    boolean https = url.startsWith("https://");
    if (!https && !url.startsWith("http://")) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "agent.control-plane-url must start with http:// or https://, got: " + url);
    }
    String base = url.substring(url.indexOf("://") + 3);
    while (base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }
    return URI.create((https ? "wss://" : "ws://") + base + AGENT_WS_PATH);
  }

  private void startScheduler() {
    Duration interval = properties.getHeartbeatInterval();
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            runnable -> {
              Thread thread = new Thread(runnable, "kailash-agent-scheduler");
              thread.setDaemon(true);
              return thread;
            });
    long periodMs = interval.toMillis();
    scheduler.scheduleAtFixedRate(this::heartbeatOnce, periodMs, periodMs, TimeUnit.MILLISECONDS);
    scheduler.scheduleAtFixedRate(
        this::ensureConnection, periodMs, periodMs, TimeUnit.MILLISECONDS);
  }

  @Override
  public void destroy() {
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
    connected.set(false);
    registered.set(false);
    client.shutdown();
  }
}
