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
import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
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
  private final PgPluginProperties pgProperties;
  private final URI wsUri;

  private final AtomicInteger connectionsEstablished = new AtomicInteger();
  private final AtomicReference<RegistrationState> registration =
      new AtomicReference<>(new RegistrationState());
  private final AtomicReference<String> agentVersion = new AtomicReference<>();
  private final AtomicReference<String> engineVersion = new AtomicReference<>();
  private final AtomicReference<RegisterFailure> rejectFailure = new AtomicReference<>();
  private final AtomicReference<HeartbeatTask> heartbeatTask = new AtomicReference<>();
  private ScheduledExecutorService scheduler;

  public AgentConnectionRunner(
      AgentInstanceProperties properties,
      LocalAgentInstanceCatalog catalog,
      AgentDriverRegistry registry,
      AgentOperationExecutor executor,
      AgentTokenClient tokenClient,
      JsonRpcClient client,
      BuildProperties buildProperties) {
    this(
        properties,
        catalog,
        registry,
        executor,
        tokenClient,
        client,
        buildProperties,
        new PgPluginProperties());
  }

  @Autowired
  public AgentConnectionRunner(
      AgentInstanceProperties properties,
      LocalAgentInstanceCatalog catalog,
      AgentDriverRegistry registry,
      AgentOperationExecutor executor,
      AgentTokenClient tokenClient,
      JsonRpcClient client,
      BuildProperties buildProperties,
      PgPluginProperties pgProperties) {
    this.properties = properties;
    this.catalog = catalog;
    this.registry = registry;
    this.executor = executor;
    this.tokenClient = tokenClient;
    this.client = client;
    this.buildProperties = buildProperties;
    this.pgProperties = pgProperties;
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

    startScheduler();
    client.connect(wsUri, authorization);
    log.info(
        "[kailash-agent] connection runner started: wsUri={}, connectionMaintenanceInterval={},"
            + " declaredInstances={}, builtinDrivers={}",
        wsUri,
        properties.getHeartbeatInterval(),
        catalog.size(),
        registry.categories());
  }

  void onConnected() {
    Object token = client.connectionToken();
    RegistrationState current;
    RegistrationState next;
    do {
      current = registration.get();
      if (current.stopped()) {
        return;
      }
      if (current.connected()
          && current.inFlight()
          && sameToken(current.connectionToken(), token)) {
        return;
      }
      next = current.connected(token);
    } while (!registration.compareAndSet(current, next));
    connectionsEstablished.incrementAndGet();
    cancelHeartbeat(current.generation(), current.connectionToken());
    sendRegister(next.generation(), token);
  }

  @SuppressWarnings("PMD.AvoidCatchingThrowable")
  private void sendRegister(int gen, Object token) {
    if (!isCurrentConnection(gen, token)) {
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
    response.whenComplete(
        (result, error) -> {
          try {
            onRegisterResult(gen, token, result, error, startedAtNanos);

          } catch (Throwable e) {

            log.error(
                "[kailash-agent] register result handling failed unexpectedly: generation={},"
                    + " agentVersion={}",
                gen,
                agentVersion.get(),
                e);
          }
        });
  }

  private void onRegisterResult(
      int gen, Object token, JsonRpcResponse response, Throwable error, long startedAtNanos) {
    RegisterOutcome outcome = classify(response, error);
    switch (outcome.kind()) {
      case ACCEPTED -> {
        AgentMessages.RegisterResponse accepted =
            (AgentMessages.RegisterResponse) outcome.response();
        if (!acceptRegistration(gen, token)) {
          logStaleRegisterResult(gen);
          return;
        }
        engineVersion.set(accepted.engineVersion());
        scheduleHeartbeat(gen, token, accepted.heartbeatIntervalSeconds());
        reportUnconfirmedResults(gen, token);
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
        if (!finishRegisterWithoutAcceptance(gen, token)) {
          logStaleRegisterResult(gen);
          return;
        }
        logRegisterRetryableFailure(error, response);
        client.disconnect();
      }
      case TERMINAL -> stopChannel(gen, token, outcome.failure());
    }
  }

  private void logRegisterRetryableFailure(Throwable error, JsonRpcResponse response) {
    if (isRegisterInterruptedByDisconnect(error)) {
      log.warn(
          "[kailash-agent] connection lost while registering, automatic reconnect will follow:"
              + " agentVersion={}",
          agentVersion.get());
      return;
    }
    log.warn(
        "[kailash-agent] register retryable failure, disconnecting for automatic reconnect:"
            + " agentVersion={}, detail={}",
        agentVersion.get(),
        error != null ? error.getMessage() : response.error());
  }

  private static boolean isRegisterInterruptedByDisconnect(Throwable error) {
    return error instanceof JsonRpcException rpcError
        && rpcError.getErrorCode() == IjsonrpcErrorCode.CONNECTION_FAILED
        && rpcError.getMessage() != null
        && ("superseded".equals(rpcError.getMessage())
            || rpcError.getMessage().startsWith("disconnected"));
  }

  boolean acceptRegistration(int gen, Object token) {
    while (true) {
      RegistrationState current = registration.get();
      if (!current.matches(gen, token) || !current.inFlight()) {
        return false;
      }
      if (registration.compareAndSet(current, current.accepted())) {
        return true;
      }
    }
  }

  private boolean finishRegisterWithoutAcceptance(int gen, Object token) {
    while (true) {
      RegistrationState current = registration.get();
      if (!current.matches(gen, token) || !current.inFlight()) {
        return false;
      }
      if (registration.compareAndSet(current, current.registerFinished())) {
        return true;
      }
    }
  }

  private void logStaleRegisterResult(int gen) {
    if (log.isDebugEnabled()) {
      RegistrationState current = registration.get();
      log.debug(
          "[kailash-agent] stale register result ignored: generation={}, currentGeneration={},"
              + " connected={}, stopped={}",
          gen,
          current.generation(),
          current.connected(),
          current.stopped());
    }
  }

  void onDisconnected() {
    RegistrationState current;
    do {
      current = registration.get();
    } while (!registration.compareAndSet(current, current.disconnected()));
    cancelHeartbeat(current.generation(), current.connectionToken());
  }

  private void scheduleHeartbeat(int gen, Object token, long seconds) {
    if (!reserveHeartbeat(gen, token)) {
      return;
    }
    long periodMs = TimeUnit.SECONDS.toMillis(seconds);
    ScheduledFuture<?> future =
        scheduler.scheduleAtFixedRate(
            () -> heartbeatOnce(gen, token), periodMs, periodMs, TimeUnit.MILLISECONDS);
    if (!isHeartbeatReserved(gen, token)) {
      future.cancel(false);
      return;
    }
    installHeartbeatTask(new HeartbeatTask(gen, token, future));
  }

  private boolean reserveHeartbeat(int gen, Object token) {
    while (true) {
      RegistrationState current = registration.get();
      if (!isCurrent(gen, token) || current.heartbeatGeneration() != 0) {
        return false;
      }
      if (registration.compareAndSet(current, current.heartbeatReserved())) {
        return true;
      }
    }
  }

  private boolean isHeartbeatReserved(int gen, Object token) {
    RegistrationState current = registration.get();
    return isCurrent(gen, token) && current.heartbeatGeneration() == gen;
  }

  @SuppressWarnings("PMD.CompareObjectsWithEquals")
  void installHeartbeatTask(HeartbeatTask task) {
    while (true) {
      if (!isHeartbeatReserved(task.generation(), task.connectionToken())) {
        task.future().cancel(false);
        return;
      }
      HeartbeatTask current = heartbeatTask.get();
      if (current == null) {
        if (heartbeatTask.compareAndSet(null, task)) {
          return;
        }
      } else {
        if (current.generation() >= task.generation()) {
          if (current != task) {
            task.future().cancel(false);
          }
          return;
        }
        current.future().cancel(false);
        if (heartbeatTask.compareAndSet(current, null)) {
          continue;
        }
      }
    }
  }

  private void cancelHeartbeat(int gen, Object token) {
    while (true) {
      HeartbeatTask current = heartbeatTask.get();
      if (current == null
          || current.generation() != gen
          || !sameToken(current.connectionToken(), token)) {
        return;
      }
      if (heartbeatTask.compareAndSet(current, null)) {
        current.future().cancel(false);
        return;
      }
    }
  }

  private boolean isCurrentConnection(int gen, Object token) {
    RegistrationState current = registration.get();
    return current.matches(gen, token) && current.connected() && !current.stopped();
  }

  private boolean isCurrent(int gen, Object token) {
    RegistrationState current = registration.get();
    return current.matches(gen, token)
        && current.connected()
        && current.registered()
        && !current.stopped();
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

  private void stopChannel(int gen, Object token, RegisterFailure failure) {
    if (failure == null) {
      return;
    }
    RegistrationState current;
    do {
      current = registration.get();
      if (!current.matches(gen, token) || !current.inFlight() || current.stopped()) {
        return;
      }
    } while (!registration.compareAndSet(current, current.terminal()));
    rejectFailure.set(failure);
    log.warn(
        "[kailash-agent] register channel stopped: agentVersion={}, engineVersion={},"
            + " httpStatus={}, messageKey={}, message={}",
        agentVersion.get(),
        engineVersion.get(),
        failure.httpStatus(),
        failure.messageKey(),
        failure.message());
    cancelHeartbeat(gen, token);
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
    client.shutdown();
  }

  private void reportUnconfirmedResults(int gen, Object token) {
    if (!isCurrent(gen, token)) {
      return;
    }
    sendResults(gen, token, executor.drainCompletedReports());
  }

  private void sendResults(List<AgentMessages.OpReport> reports) {
    RegistrationState current = registration.get();
    sendResults(current.generation(), current.connectionToken(), reports);
  }

  void sendResults(int gen, Object token, List<AgentMessages.OpReport> reports) {
    if (reports.isEmpty() || !isCurrent(gen, token)) {
      return;
    }
    if (reports.size() == 1) {
      if (!notifyIfCurrent(gen, token, NOTIFY_AGENT_RESULTS, reports)) {
        return;
      }
      log.info(
          "[kailash-agent] unconfirmed results submitted to send layer via agent.results, count={},"
              + " chunks={}",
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
        if (!notifyIfCurrent(gen, token, NOTIFY_AGENT_RESULTS, List.copyOf(chunk))) {
          return;
        }
        chunks++;
        chunk.clear();
        chunkBytes = emptyBytes;
        addedBytes = itemBytes;
      }
      chunk.add(report);
      chunkBytes += addedBytes;
    }
    if (!chunk.isEmpty()) {
      if (!notifyIfCurrent(gen, token, NOTIFY_AGENT_RESULTS, List.copyOf(chunk))) {
        return;
      }
      chunks++;
    }
    log.info(
        "[kailash-agent] unconfirmed results submitted to send layer via agent.results, count={},"
            + " chunks={}",
        reports.size(),
        chunks);
  }

  private boolean notifyIfCurrent(int gen, Object token, String method, Object params) {
    if (!isCurrent(gen, token)) {
      return false;
    }
    client.notify(token, method, params);
    return true;
  }

  public ChannelHealth channelHealth() {
    RegisterFailure failure = rejectFailure.get();
    RegistrationState state = registration.get();
    return new ChannelHealth(
        state.connected(),
        state.registered(),
        state.stopped(),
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

  record RegistrationState(
      int generation,
      boolean connected,
      boolean registered,
      boolean inFlight,
      boolean stopped,
      int heartbeatGeneration,
      Object connectionToken) {

    RegistrationState() {
      this(0, false, false, false, false, 0, null);
    }

    RegistrationState connected(Object token) {
      return new RegistrationState(generation + 1, true, false, true, stopped, 0, token);
    }

    RegistrationState accepted() {
      return new RegistrationState(
          generation, connected, true, false, stopped, heartbeatGeneration, connectionToken);
    }

    RegistrationState registerFinished() {
      return new RegistrationState(
          generation, connected, false, false, stopped, heartbeatGeneration, connectionToken);
    }

    RegistrationState disconnected() {
      return new RegistrationState(generation, false, false, false, stopped, 0, null);
    }

    RegistrationState terminal() {
      return new RegistrationState(generation, false, false, false, true, 0, null);
    }

    RegistrationState heartbeatReserved() {
      return new RegistrationState(
          generation, connected, registered, inFlight, stopped, generation, connectionToken);
    }

    boolean matches(int expectedGeneration, Object expectedToken) {
      return generation == expectedGeneration && sameToken(connectionToken, expectedToken);
    }
  }

  @SuppressWarnings("PMD.CompareObjectsWithEquals")
  private static boolean sameToken(Object left, Object right) {
    return left == right;
  }

  record HeartbeatTask(int generation, Object connectionToken, ScheduledFuture<?> future) {}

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
    if (registration.get().stopped()) {
      return;
    }
    try {
      client.connect(wsUri, tokenClient.authorizationHeader());
    } catch (Exception e) {
      log.warn("[kailash-agent] connection ensure cycle failed, retry next tick", e);
    }
  }

  void heartbeatOnce(int gen, Object token) {
    if (!isCurrent(gen, token)) {
      cancelHeartbeat(gen, token);
      return;
    }
    try {
      List<AgentMessages.HeartbeatRequest.AgentInstanceHealth> reports =
          properties.getInstances().stream().map(this::probeInstance).toList();
      notifyIfCurrent(gen, token, NOTIFY_HEARTBEAT, new AgentMessages.HeartbeatRequest(reports));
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
                        supportedVersionsOf(instance.getCategory()),
                        capabilitiesOf(instance.getCategory()),
                        poolOf(instance),
                        instance.getPoolEndpoint(),
                        "postgresql".equals(instance.getCategory())
                            ? pgProperties.getPoolSize()
                            : null,
                        "postgresql".equals(instance.getCategory())
                            ? pgProperties.getWorkerPoolSize()
                            : null))
            .toList();
    return new AgentMessages.RegisterRequest(
        agentVersion.get(),
        instances,
        new AgentMessages.RegisterRequest.PoolSwitches(
            new AgentMessages.RegisterRequest.LayerSwitch(
                properties.getPool().getEmpty().isEnabled()),
            new AgentMessages.RegisterRequest.LayerSwitch(
                properties.getPool().getInitialized().isEnabled())));
  }

  private List<String> capabilitiesOf(String category) {
    return registry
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
    while (true) {
      RegistrationState current = registration.get();
      if (registration.compareAndSet(current, current.terminal())) {
        break;
      }
    }
    HeartbeatTask task = heartbeatTask.getAndSet(null);
    if (task != null) {
      task.future().cancel(false);
    }
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
    client.shutdown();
  }
}
