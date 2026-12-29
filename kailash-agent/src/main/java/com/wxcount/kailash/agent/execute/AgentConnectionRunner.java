/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.ijsonrpc.IjsonrpcErrorCode;
import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.contract.ProductVersion;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceDeclarationValidator;
import com.wxcount.kailash.agentcore.kernel.AgentInstancePreparation;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentOperationExecutor;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentConnectionRunner implements ApplicationRunner, DisposableBean {

  static final String AGENT_WS_PATH = "/api/internal/dataplane/agent-ws";

  static final String METHOD_REGISTER = "agent.register";

  static final String NOTIFY_HEARTBEAT = "agent.heartbeat";

  static final String NOTIFY_AGENT_RESULTS = "agent.results";

  private static final JsonMapper REGISTER_MAPPER =
      JsonMapper.builder().disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT).build();

  private final AgentInstanceProperties properties;
  private final LocalAgentInstanceCatalog catalog;
  private final AgentDriverRegistry registry;
  private final AgentOperationExecutor executor;
  private final AgentTokenClient tokenClient;
  private final JsonRpcClient client;
  private final BuildProperties buildProperties;
  private final URI wsUri;

  private final AtomicBoolean connected = new AtomicBoolean();
  private final AtomicBoolean registered = new AtomicBoolean();
  private final AtomicBoolean stopped = new AtomicBoolean();
  private final AtomicBoolean registerInFlight = new AtomicBoolean();
  private final AtomicInteger connectionsEstablished = new AtomicInteger();
  private final AtomicInteger generation = new AtomicInteger();
  private final AtomicReference<String> agentVersion = new AtomicReference<>();
  private final AtomicReference<String> engineVersion = new AtomicReference<>();
  private final AtomicReference<RegisterFailure> rejectFailure = new AtomicReference<>();
  private final AtomicReference<ScheduledFuture<?>> heartbeatTask = new AtomicReference<>();
  private ScheduledExecutorService scheduler;

  public AgentConnectionRunner(
      AgentInstanceProperties properties,
      LocalAgentInstanceCatalog catalog,
      AgentDriverRegistry registry,
      AgentOperationExecutor executor,
      AgentTokenClient tokenClient,
      JsonRpcClient client,
      BuildProperties buildProperties) {
    this.properties = properties;
    this.catalog = catalog;
    this.registry = registry;
    this.executor = executor;
    this.tokenClient = tokenClient;
    this.client = client;
    this.buildProperties = buildProperties;
    this.agentVersion.set(buildProperties.getVersion());
    this.wsUri = deriveWsUri(properties.getControlPlaneUrl());

    executor.resultsSink(this::sendResults);
  }

  @Override
  public void run(ApplicationArguments args) {
    ProductVersion parsedVersion = ProductVersion.parse(buildProperties.getVersion());
    agentVersion.set(parsedVersion.toString());

    AgentInstanceDeclarationValidator.validateDeclarations(properties, registry, catalog);

    AgentInstancePreparation.prepareInstances(properties, registry, catalog);
    client.onAck(executor::handleAck);
    client.onConnected(this::onConnected);
    client.onDisconnected(this::onDisconnected);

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
    registered.set(false);
    connectionsEstablished.incrementAndGet();
    sendRegister(generation.incrementAndGet());
  }

  private void sendRegister(int gen) {
    if (stopped.get() || !registerInFlight.compareAndSet(false, true)) {
      return;
    }
    log.info(
        "[kailash-agent] register requested: agentVersion={}, instances={}, timeout={}",
        agentVersion.get(),
        properties.getInstances().size(),
        properties.getRegisterTimeout());
    long startedAtNanos = System.nanoTime();
    CompletableFuture<JsonRpcResponse> response =
        client.invoke(METHOD_REGISTER, registerRequest(), properties.getRegisterTimeout());
    response.whenComplete((result, error) -> onRegisterResult(gen, result, error, startedAtNanos));
  }

  private void onRegisterResult(
      int gen, JsonRpcResponse response, Throwable error, long startedAtNanos) {
    registerInFlight.set(false);
    if (stopped.get() || gen != generation.get() || !connected.get()) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[kailash-agent] stale register result ignored: generation={}, currentGeneration={},"
                + " connected={}, stopped={}",
            gen,
            generation.get(),
            connected.get(),
            stopped.get());
      }
      return;
    }
    RegisterOutcome outcome = classify(response, error);
    switch (outcome.kind()) {
      case ACCEPTED -> {
        AgentMessages.RegisterResponse accepted =
            (AgentMessages.RegisterResponse) outcome.response();
        engineVersion.set(accepted.engineVersion());
        scheduleHeartbeat(accepted.heartbeatIntervalSeconds());
        registered.set(true);
        reportUnconfirmedResults();
        log.info(
            "[kailash-agent] register accepted: agentVersion={}, engineVersion={},"
                + " heartbeatIntervalSeconds={}, connectionsEstablished={}, elapsedMs={}",
            agentVersion.get(),
            engineVersion.get(),
            accepted.heartbeatIntervalSeconds(),
            connectionsEstablished.get(),
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos));
      }
      case RETRYABLE -> {
        log.warn(
            "[kailash-agent] register retryable failure, disconnecting for automatic reconnect:"
                + " agentVersion={}, detail={}",
            agentVersion.get(),
            error != null ? error.getMessage() : response.error());
        client.disconnect();
      }
      case TERMINAL -> stopChannel(outcome.failure());
    }
  }

  void onDisconnected() {
    connected.set(false);
    registered.set(false);
    registerInFlight.set(false);
    cancelHeartbeat();
  }

  private void scheduleHeartbeat(long seconds) {
    cancelHeartbeat();
    long periodMs = TimeUnit.SECONDS.toMillis(seconds);
    heartbeatTask.set(
        scheduler.scheduleAtFixedRate(
            this::heartbeatOnce, periodMs, periodMs, TimeUnit.MILLISECONDS));
  }

  private void cancelHeartbeat() {
    ScheduledFuture<?> task = heartbeatTask.get();
    if (task != null) {
      task.cancel(false);
    }
  }

  static RegisterOutcome classify(JsonRpcResponse response, Throwable error) {
    if (error != null) {
      if (error instanceof JsonRpcException rpcError
          && rpcError.getErrorCode() == IjsonrpcErrorCode.MESSAGE_TOO_LARGE) {
        return RegisterOutcome.terminal(
            new RegisterFailure(0, "ijsonrpc.message_too_large", error.getMessage()));
      }
      return RegisterOutcome.retryable();
    }
    if (response == null) {
      return invalidResponse("register response is null");
    }
    JsonRpcError rpcError = response.error();
    if (rpcError != null) {
      return classifyError(rpcError);
    }
    try {
      AgentMessages.RegisterResponse accepted =
          REGISTER_MAPPER.convertValue(response.result(), AgentMessages.RegisterResponse.class);
      if (accepted == null
          || accepted.engineVersion() == null
          || !accepted.engineVersion().matches(ProductVersion.WIRE_PATTERN)
          || accepted.heartbeatIntervalSeconds() < 1
          || accepted.heartbeatIntervalSeconds() > 3600) {
        return invalidResponse("invalid register response: " + response.result());
      }
      return RegisterOutcome.accepted(accepted);
    } catch (JacksonException e) {
      return invalidResponse("unparseable register response: " + response.result());
    }
  }

  private static RegisterOutcome classifyError(JsonRpcError rpcError) {
    Object data = rpcError.data();
    if (data instanceof Map<?, ?> fields && fields.get("httpStatus") instanceof Number status) {
      int httpStatus = status.intValue();
      if (httpStatus >= 400 && httpStatus <= 499) {
        return RegisterOutcome.terminal(
            new RegisterFailure(
                httpStatus, stringField(fields, "messageKey"), stringField(fields, "message")));
      }
    }
    if (rpcError.code() == JsonRpcError.METHOD_NOT_FOUND) {
      return RegisterOutcome.terminal(
          new RegisterFailure(0, "ijsonrpc.METHOD_NOT_FOUND", rpcError.message()));
    }
    if (rpcError.code() == JsonRpcError.REQUEST_TOO_LARGE) {
      return RegisterOutcome.terminal(
          new RegisterFailure(0, "ijsonrpc.REQUEST_TOO_LARGE", rpcError.message()));
    }
    return RegisterOutcome.retryable();
  }

  private static String stringField(Map<?, ?> fields, String key) {
    Object value = fields.get(key);
    return value instanceof String text ? text : null;
  }

  private static RegisterOutcome invalidResponse(String detail) {
    return RegisterOutcome.terminal(new RegisterFailure(0, "invalid_register_response", detail));
  }

  private void stopChannel(RegisterFailure failure) {
    if (failure == null || !stopped.compareAndSet(false, true)) {
      return;
    }
    registered.set(false);
    rejectFailure.set(failure);
    log.warn(
        "[kailash-agent] register channel stopped: agentVersion={}, engineVersion={},"
            + " httpStatus={}, messageKey={}, message={}",
        agentVersion.get(),
        engineVersion.get(),
        failure.httpStatus(),
        failure.messageKey(),
        failure.message());
    cancelHeartbeat();
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
    client.shutdown();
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
    RegisterFailure failure = rejectFailure.get();
    return new ChannelHealth(
        connected.get(),
        registered.get(),
        stopped.get(),
        connectionsEstablished.get(),
        failure == null ? 0 : failure.httpStatus(),
        failure == null ? null : failure.messageKey(),
        agentVersion.get(),
        engineVersion.get());
  }

  public record ChannelHealth(
      boolean connected,
      boolean registered,
      boolean stopped,
      int connectionsEstablished,
      int rejectHttpStatus,
      String rejectMessageKey,
      String agentVersion,
      String engineVersion) {}

  record RegisterFailure(int httpStatus, String messageKey, String message) {}

  enum RegisterKind {
    ACCEPTED,
    RETRYABLE,
    TERMINAL
  }

  record RegisterOutcome(RegisterKind kind, Object response, RegisterFailure failure) {
    static RegisterOutcome accepted(AgentMessages.RegisterResponse response) {
      return new RegisterOutcome(RegisterKind.ACCEPTED, response, null);
    }

    static RegisterOutcome retryable() {
      return new RegisterOutcome(RegisterKind.RETRYABLE, null, null);
    }

    static RegisterOutcome terminal(RegisterFailure failure) {
      return new RegisterOutcome(RegisterKind.TERMINAL, null, failure);
    }
  }

  void ensureConnection() {
    if (stopped.get()) {
      return;
    }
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
    return new AgentMessages.RegisterRequest(agentVersion.get(), instances);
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
    scheduler.scheduleAtFixedRate(
        this::ensureConnection, periodMs, periodMs, TimeUnit.MILLISECONDS);
  }

  @Override
  public void destroy() {
    cancelHeartbeat();
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
    connected.set(false);
    registered.set(false);
    client.shutdown();
  }
}
