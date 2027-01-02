/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.ijsonrpc.IjsonrpcErrorCode;
import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties.Instance;
import com.wxcount.kailash.agentcore.kernel.AgentOperationExecutor;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.boot.info.BuildProperties;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentConnectionRunnerTest {

  private static final URI EXPECTED_WS_URI =
      URI.create("ws://cp:18080/api/internal/dataplane/agent-ws");

  private AgentInstanceProperties properties;
  private ProbeDriver driver;
  private FakeTokenClient tokenClient;
  private JsonRpcClient client;
  private AgentOperationExecutor executor;
  private AgentConnectionRunner runner;
  private CompletableFuture<JsonRpcResponse> registerFuture;
  private Object currentToken;

  @BeforeEach
  void setUp() {
    properties = new AgentInstanceProperties();
    properties.setControlPlaneUrl("http://cp:18080/");
    properties.setUsername("agent-1");
    properties.setPassword("pw");
    properties.setHeartbeatInterval(Duration.ofSeconds(10));
    properties.getSnapshot().setDir(java.nio.file.Path.of(System.getProperty("java.io.tmpdir")));
    properties.setInstances(List.of(instance("inst-1", "testcat")));
    driver = new ProbeDriver();
    tokenClient = new FakeTokenClient("tok-1");
    client = mock(JsonRpcClient.class);
    currentToken = new Object();
    when(client.connectionToken()).thenAnswer(invocation -> currentToken);
    executor = mock(AgentOperationExecutor.class);

    when(executor.drainCompletedReports()).thenReturn(java.util.List.of());
    stubRegister();
    runner = newRunner();
  }

  @AfterEach
  void tearDown() {
    runner.destroy();
  }

  @Test
  void runConnectsWithBearerTokenAndWiresCallbacks() throws Exception {
    runner.run(null);

    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<String>> ackCaptor = ArgumentCaptor.forClass(Consumer.class);
    verify(client).onAck(ackCaptor.capture());
    ackCaptor.getValue().accept("op-1");
    verify(executor).handleAck("op-1");

    ArgumentCaptor<Runnable> connectedCaptor = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onConnected(connectedCaptor.capture());
    connectedCaptor.getValue().run();
    verify(client).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));

    ArgumentCaptor<Runnable> disconnectedCaptor = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onDisconnected(disconnectedCaptor.capture());
    disconnectedCaptor.getValue().run();
    assertThat(runner.channelHealth().connected()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
  }

  @Test
  void runSchedulesHeartbeatEvenWhenFirstRegisterResponseArrivesBeforeStartScheduler()
      throws Exception {
    AtomicReference<Runnable> connectedDuringConnect = new AtomicReference<>();
    doAnswer(
            invocation -> {

              connectedDuringConnect.get().run();
              registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
              return null;
            })
        .when(client)
        .connect(any(), any());
    doAnswer(
            invocation -> {
              connectedDuringConnect.set(invocation.getArgument(0));
              return null;
            })
        .when(client)
        .onConnected(any());

    assertThatCode(() -> runner.run(null)).doesNotThrowAnyException();

    assertThat(runner.channelHealth().registered()).isTrue();
    assertThat(runner.channelHealth().engineVersion()).isEqualTo("1.2.3");

    verify(client, timeout(3000)).notify(any(), eq("agent.heartbeat"), any());
  }

  @Test
  void runFailsFastWhenLoginFails() throws Exception {
    tokenClient.failure =
        new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, "control plane down");

    assertThatThrownBy(() -> runner.run(null)).isInstanceOf(ServiceUnavailableException.class);
    verify(client, never()).connect(any(), any());
  }

  @Test
  void runRejectsUnparseableBuildVersion() {
    runner =
        new AgentConnectionRunner(
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            executor,
            tokenClient,
            client,
            buildProperties("0.12.0-rc1"));

    assertThatThrownBy(() -> runner.run(null)).isInstanceOf(InternalErrorException.class);
    verify(client, never()).connect(any(), any());
  }

  @Test
  void runSendsRegisterOnlyAfterConnectAndWaitsForResponse() {
    runner.run(null);

    ArgumentCaptor<Runnable> connected = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onConnected(connected.capture());
    connected.getValue().run();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    var inOrder = inOrder(client);
    inOrder.verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");
    inOrder
        .verify(client)
        .invoke(eq("agent.register"), params.capture(), eq(Duration.ofSeconds(30)));
    assertThat(((AgentMessages.RegisterRequest) params.getValue()).agentVersion())
        .isEqualTo("0.11.5");
    assertThat(runner.channelHealth().registered()).isFalse();
    assertThat(runner.channelHealth().agentVersion()).isEqualTo("0.11.5");
    assertThat(runner.channelHealth().engineVersion()).isNull();
    verify(client, never()).notify(any(), eq("agent.results"), any());
    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
  }

  @Test
  void registerReportsConfiguredPgWorkerPoolSize() {
    properties.setInstances(List.of(instance("pg-1", "postgresql")));
    var pg = new com.wxcount.kailash.plugin.pg.driver.PgPluginProperties();
    pg.setPoolSize(9);
    pg.setWorkerPoolSize(5);
    runner =
        new AgentConnectionRunner(
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            executor,
            tokenClient,
            client,
            buildProperties("0.11.5"),
            pg);

    runner.run(null);
    runner.onConnected();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).invoke(eq("agent.register"), params.capture(), eq(Duration.ofSeconds(30)));
    var spec = ((AgentMessages.RegisterRequest) params.getValue()).instances().getFirst();
    assertThat(spec.pgPoolSize()).isEqualTo(9);
    assertThat(spec.pgWorkerPoolSize()).isEqualTo(5);
  }

  @Test
  void registerAcceptedAppliesIntervalAndReportsResults() throws Exception {
    properties.setHeartbeatInterval(Duration.ofMillis(80));
    runner = newRunner();
    runner.run(null);
    runner.onConnected();
    var unconfirmed =
        List.of(new AgentMessages.OpReport("op-1", "completed", "SUCCEEDED", "{\"ok\":true}"));
    when(executor.drainCompletedReports()).thenReturn(unconfirmed);

    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));

    assertThat(runner.channelHealth().registered()).isTrue();
    assertThat(runner.channelHealth().engineVersion()).isEqualTo("1.2.3");
    var inOrder = inOrder(client);
    inOrder.verify(client).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));
    inOrder.verify(client).notify(any(), eq("agent.results"), eq(unconfirmed));
    awaitHeartbeatTick();
  }

  @Test
  void registerRejectedWith4xxStopsChannelAndKeepsProcess() throws Exception {
    properties.setHeartbeatInterval(Duration.ofMillis(80));
    runner = newRunner();
    runner.run(null);
    runner.onConnected();
    registerFuture.complete(registerRejected(409));

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().registered()).isFalse();
    assertThat(runner.channelHealth().rejectHttpStatus()).isEqualTo(409);
    assertThat(runner.channelHealth().rejectMessageKey())
        .isEqualTo("kailash.slot.instance_agent_mismatch");
    verify(client).shutdown();
    verify(client, never()).disconnect();
    Thread.sleep(160);
    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
    int tokenCallsBeforeStop = tokenClient.calls.get();
    runner.ensureConnection();
    assertThat(tokenClient.calls.get()).isEqualTo(tokenCallsBeforeStop);
    clearInvocations(client);
    runner.ensureConnection();
    verify(client, never()).connect(any(), any());
  }

  @Test
  void terminalFailureLogsCompleteReasonAtWarn() {
    runner.onConnected();
    ListAppender<ILoggingEvent> appender = attachRunnerLogAppender();
    try {
      registerFuture.complete(registerRejected(409));

      assertThat(appender.list)
          .filteredOn(event -> event.getLevel() == Level.WARN)
          .extracting(ILoggingEvent::getFormattedMessage)
          .anySatisfy(
              message ->
                  assertThat(message)
                      .contains("register channel stopped")
                      .contains("agentVersion=0.11.5")
                      .contains("engineVersion=null")
                      .contains("httpStatus=409")
                      .contains("messageKey=kailash.slot.instance_agent_mismatch")
                      .contains("message=instance owned by another agent"));
    } finally {
      detachRunnerLogAppender(appender);
    }
  }

  @Test
  void registerInterruptedByDisconnectLogsConnectionLost() {
    runner.onConnected();
    ListAppender<ILoggingEvent> appender = attachRunnerLogAppender();
    try {
      registerFuture.completeExceptionally(
          new JsonRpcException(IjsonrpcErrorCode.CONNECTION_FAILED, "disconnected"));

      assertThat(appender.list)
          .filteredOn(event -> event.getLevel() == Level.WARN)
          .extracting(ILoggingEvent::getFormattedMessage)
          .anySatisfy(
              message ->
                  assertThat(message)
                      .contains(
                          "connection lost while registering, automatic reconnect will follow")
                      .contains("agentVersion=0.11.5"))
          .noneSatisfy(
              message -> assertThat(message).contains("disconnecting for automatic reconnect"));
    } finally {
      detachRunnerLogAppender(appender);
    }
    assertThat(runner.channelHealth().stopped()).isFalse();
  }

  @Test
  void registerResultHandlingFailureIsLoggedAtErrorAndNotEscalated() {
    runner.onConnected();
    doThrow(new IllegalStateException("executor shut down")).when(client).disconnect();
    ListAppender<ILoggingEvent> appender = attachRunnerLogAppender();
    try {
      assertThatCode(
              () ->
                  registerFuture.completeExceptionally(
                      new JsonRpcException(IjsonrpcErrorCode.INVOKE_TIMEOUT, "invoke timeout")))
          .doesNotThrowAnyException();

      assertThat(appender.list)
          .filteredOn(event -> event.getLevel() == Level.ERROR)
          .extracting(ILoggingEvent::getFormattedMessage)
          .anySatisfy(
              message ->
                  assertThat(message)
                      .contains("register result handling failed unexpectedly")
                      .contains("agentVersion=0.11.5"));
      assertThat(appender.list)
          .filteredOn(
              event ->
                  event.getLevel() == Level.ERROR
                      && event
                          .getFormattedMessage()
                          .contains("register result handling failed unexpectedly"))
          .extracting(ILoggingEvent::getThrowableProxy)
          .isNotNull();
    } finally {
      detachRunnerLogAppender(appender);
    }
    assertThat(runner.channelHealth().stopped()).isFalse();
  }

  @Test
  void registerSupersededByKeepAliveReconnectLogsConnectionNoLongerOurs() {
    runner.onConnected();
    ListAppender<ILoggingEvent> appender = attachRunnerLogAppender();
    try {
      registerFuture.completeExceptionally(
          new JsonRpcException(IjsonrpcErrorCode.CONNECTION_FAILED, "superseded"));

      assertThat(appender.list)
          .filteredOn(event -> event.getLevel() == Level.WARN)
          .extracting(ILoggingEvent::getFormattedMessage)
          .anySatisfy(
              message ->
                  assertThat(message)
                      .contains(
                          "connection lost while registering, automatic reconnect will follow"))
          .noneSatisfy(
              message -> assertThat(message).contains("disconnecting for automatic reconnect"));
    } finally {
      detachRunnerLogAppender(appender);
    }
    assertThat(runner.channelHealth().stopped()).isFalse();
  }

  @Test
  void registerTimeoutLogsDisconnectingForReconnect() {
    runner.onConnected();
    ListAppender<ILoggingEvent> appender = attachRunnerLogAppender();
    try {
      registerFuture.completeExceptionally(
          new JsonRpcException(IjsonrpcErrorCode.INVOKE_TIMEOUT, "timeout"));

      assertThat(appender.list)
          .filteredOn(event -> event.getLevel() == Level.WARN)
          .extracting(ILoggingEvent::getFormattedMessage)
          .anySatisfy(
              message ->
                  assertThat(message)
                      .contains("register retryable failure, disconnecting for automatic reconnect")
                      .contains("agentVersion=0.11.5")
                      .contains("detail=timeout"));
    } finally {
      detachRunnerLogAppender(appender);
    }
    verify(client).disconnect();
  }

  @Test
  void registerErrorResponseLogsDisconnectingWithPeerErrorDetail() {
    runner.onConnected();
    ListAppender<ILoggingEvent> appender = attachRunnerLogAppender();
    try {
      registerFuture.complete(
          JsonRpcResponse.failure(1, new JsonRpcError(JsonRpcError.INTERNAL_ERROR, "boom", null)));

      assertThat(appender.list)
          .filteredOn(event -> event.getLevel() == Level.WARN)
          .extracting(ILoggingEvent::getFormattedMessage)
          .anySatisfy(
              message ->
                  assertThat(message)
                      .contains("register retryable failure, disconnecting for automatic reconnect")
                      .contains("agentVersion=0.11.5")
                      .contains("boom"));
    } finally {
      detachRunnerLogAppender(appender);
    }
    verify(client).disconnect();
  }

  @Test
  void registerMethodNotFoundStopsChannel() {
    runner.onConnected();
    registerFuture.complete(
        JsonRpcResponse.failure(
            1, new JsonRpcError(JsonRpcError.METHOD_NOT_FOUND, "missing", null)));

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().rejectMessageKey()).isEqualTo("ijsonrpc.METHOD_NOT_FOUND");
    verify(client).shutdown();
  }

  @Test
  void requestTooLargeErrorStopsChannel() {
    runner.onConnected();
    registerFuture.complete(
        JsonRpcResponse.failure(
            1, new JsonRpcError(JsonRpcError.REQUEST_TOO_LARGE, "request too large", null)));

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().rejectMessageKey()).isEqualTo("ijsonrpc.REQUEST_TOO_LARGE");
    verify(client).shutdown();
  }

  @ParameterizedTest
  @ValueSource(ints = {400, 499})
  void register4xxBoundariesStopChannel(int httpStatus) {
    runner.onConnected();
    registerFuture.complete(registerRejected(httpStatus));

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().rejectHttpStatus()).isEqualTo(httpStatus);
    verify(client).shutdown();
    verify(client, never()).disconnect();
  }

  @ParameterizedTest
  @ValueSource(ints = {500, 503})
  void register5xxIsRetryable(int httpStatus) {
    runner.onConnected();
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("httpStatus", httpStatus);
    data.put("messageKey", "engine.unavailable");
    data.put("message", "engine unavailable");
    registerFuture.complete(
        JsonRpcResponse.failure(
            1, new JsonRpcError(JsonRpcError.APPLICATION_ERROR, "register failed", data)));

    assertThat(runner.channelHealth().stopped()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
    verify(client).disconnect();
    verify(client, never()).shutdown();
  }

  @Test
  void oversizedRegisterRequestStopsChannel() {
    runner.onConnected();
    registerFuture.completeExceptionally(
        new JsonRpcException(IjsonrpcErrorCode.MESSAGE_TOO_LARGE, "request too large"));

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().rejectMessageKey()).isEqualTo("ijsonrpc.message_too_large");
    verify(client).shutdown();
  }

  @ParameterizedTest
  @MethodSource("invalidRegisterResults")
  void invalidSuccessResponseStopsChannel(Map<String, Object> result) throws Exception {
    properties.setHeartbeatInterval(Duration.ofMillis(80));
    runner = newRunner();
    runner.run(null);
    runner.onConnected();
    registerFuture.complete(JsonRpcResponse.success(1, result));

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().rejectMessageKey()).isEqualTo("invalid_register_response");
    verify(client).shutdown();
    Thread.sleep(160);
    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
  }

  private static Stream<Arguments> invalidRegisterResults() {
    return Stream.of(
        Arguments.of(registerResult("1.2.3", 0)),
        Arguments.of(registerResult("1.2.3", 3601)),
        Arguments.of(registerResult("1.2.3", 10.5)),
        Arguments.of(registerResult("x", 1)));
  }

  @Test
  void malformedRejectionMetadataDoesNotEscapeCallback() {
    runner.run(null);
    runner.onConnected();
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("httpStatus", 409);
    data.put("messageKey", Map.of("unexpected", true));
    data.put("message", List.of("unexpected"));

    registerFuture.complete(
        JsonRpcResponse.failure(
            1, new JsonRpcError(JsonRpcError.APPLICATION_ERROR, "register rejected", data)));

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().rejectHttpStatus()).isEqualTo(409);
    assertThat(runner.channelHealth().rejectMessageKey()).isNull();
    verify(client).shutdown();
  }

  @Test
  void registerTimeoutIsRetryableAndCallsDisconnect() {
    runner.onConnected();
    registerFuture.completeExceptionally(
        new JsonRpcException(IjsonrpcErrorCode.INVOKE_TIMEOUT, "timeout"));

    verify(client).disconnect();
    assertThat(runner.channelHealth().stopped()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
    runner.onConnected();
    verify(client, times(2)).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));
  }

  @Test
  void engineInternalErrorIsRetryable() {
    runner.onConnected();
    registerFuture.complete(
        JsonRpcResponse.failure(1, new JsonRpcError(JsonRpcError.INTERNAL_ERROR, "boom", null)));

    verify(client).disconnect();
    assertThat(runner.channelHealth().stopped()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
  }

  @Test
  void disconnectedNotificationClearsFlagsAndCancelsHeartbeat() throws Exception {
    runner.run(null);
    runner.onConnected();
    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
    awaitHeartbeatTick();
    ArgumentCaptor<Runnable> disconnected = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onDisconnected(disconnected.capture());

    disconnected.getValue().run();

    assertThat(runner.channelHealth().connected()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
    assertThat(runner.channelHealth().engineVersion()).isEqualTo("1.2.3");
    clearInvocations(client);
    Thread.sleep(1_100);
    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
  }

  @Test
  void staleRegisterResultIsIgnored() {
    runner.run(null);
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> firstRegister = registerFuture;
    ArgumentCaptor<Runnable> disconnected = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onDisconnected(disconnected.capture());
    disconnected.getValue().run();
    runner.onConnected();
    verify(client, times(2)).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));

    firstRegister.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));

    assertThat(runner.channelHealth().connected()).isTrue();
    assertThat(runner.channelHealth().registered()).isFalse();
    assertThat(runner.channelHealth().engineVersion()).isNull();
    verify(client, never()).notify(any(), eq("agent.results"), any());
    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
  }

  @Test
  void staleRegisterResultDoesNotClearNewConnectionInFlightFlag() {
    runner.run(null);
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> firstRegister = registerFuture;
    ArgumentCaptor<Runnable> disconnected = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onDisconnected(disconnected.capture());
    disconnected.getValue().run();
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> secondRegister = registerFuture;

    firstRegister.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
    runner.onConnected();

    verify(client, times(2)).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));
    assertThat(secondRegister).isNotDone();
    assertThat(runner.channelHealth().registered()).isFalse();
  }

  @Test
  void registerAcceptCasRejectsResponseAfterDisconnectAndNewConnection() throws Exception {
    when(executor.drainCompletedReports())
        .thenReturn(List.of(new AgentMessages.OpReport("op-old", "completed", "SUCCEEDED", "{}")));
    CountDownLatch casEntered = new CountDownLatch(1);
    CountDownLatch releaseCas = new CountDownLatch(1);
    runner =
        new AgentConnectionRunner(
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            executor,
            tokenClient,
            client,
            buildProperties("0.11.5")) {
          @Override
          boolean acceptRegistration(int generation, Object token) {
            if (generation == 2) {
              casEntered.countDown();
              try {
                assertThat(releaseCas.await(5, TimeUnit.SECONDS)).isTrue();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
              }
            }
            return super.acceptRegistration(generation, token);
          }
        };
    runner.run(null);
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> firstRegister = registerFuture;
    ArgumentCaptor<Runnable> disconnected = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onDisconnected(disconnected.capture());
    disconnected.getValue().run();
    currentToken = new Object();
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> secondRegister = registerFuture;
    Thread completion =
        new Thread(
            () -> secondRegister.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1))),
            "f2-register-completion");
    completion.start();
    assertThat(casEntered.await(5, TimeUnit.SECONDS)).isTrue();

    disconnected.getValue().run();
    currentToken = new Object();
    runner.onConnected();
    releaseCas.countDown();
    completion.join(5_000);

    assertThat(completion.isAlive()).isFalse();
    assertThat(firstRegister).isNotDone();
    assertThat(runner.channelHealth().connected()).isTrue();
    assertThat(runner.channelHealth().registered()).isFalse();
    assertThat(runner.channelHealth().engineVersion()).isNull();
    verify(client, times(3)).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));
    runner.onConnected();
    verify(client, times(3)).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));
    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
    verify(client, never()).notify(any(), eq("agent.results"), any());
    verify(executor, never()).drainCompletedReports();
  }

  @Test
  void staleHeartbeatInstallCannotCancelNewerConnectionHeartbeat() throws Exception {
    CountDownLatch oldInstallEntered = new CountDownLatch(1);
    CountDownLatch releaseOldInstall = new CountDownLatch(1);
    AtomicReference<AgentConnectionRunner.HeartbeatTask> oldTask = new AtomicReference<>();
    runner =
        new AgentConnectionRunner(
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            executor,
            tokenClient,
            client,
            buildProperties("0.11.5")) {
          @Override
          void installHeartbeatTask(AgentConnectionRunner.HeartbeatTask task) {
            if (task.generation() == 2) {
              oldTask.set(task);
              oldInstallEntered.countDown();
              try {
                assertThat(releaseOldInstall.await(5, TimeUnit.SECONDS)).isTrue();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
              }
            }
            super.installHeartbeatTask(task);
          }
        };
    runner.run(null);
    runner.onConnected();
    ArgumentCaptor<Runnable> disconnected = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onDisconnected(disconnected.capture());
    disconnected.getValue().run();
    currentToken = new Object();
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> secondRegister = registerFuture;
    Thread completion =
        new Thread(
            () -> secondRegister.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1))),
            "h2-register-completion");
    completion.start();
    assertThat(oldInstallEntered.await(5, TimeUnit.SECONDS)).isTrue();

    disconnected.getValue().run();
    currentToken = new Object();
    runner.onConnected();
    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
    releaseOldInstall.countDown();
    completion.join(5_000);

    assertThat(completion.isAlive()).isFalse();
    assertThat(oldTask.get().future().isCancelled()).isTrue();
    awaitHeartbeatTick();
    ArgumentCaptor<Object> token = ArgumentCaptor.forClass(Object.class);
    verify(client).notify(token.capture(), eq("agent.heartbeat"), any());
    assertThat(token.getValue()).isSameAs(currentToken);
  }

  @Test
  void staleConnectionTokenDropsHeartbeatAndResults() {
    runner.run(null);
    runner.onConnected();
    Object oldToken = currentToken;
    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
    ArgumentCaptor<Runnable> disconnected = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onDisconnected(disconnected.capture());
    disconnected.getValue().run();
    currentToken = new Object();
    runner.onConnected();
    clearInvocations(client);

    runner.heartbeatOnce(1, oldToken);
    runner.sendResults(
        1, oldToken, List.of(new AgentMessages.OpReport("op-old", "completed", "SUCCEEDED", "{}")));

    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
    verify(client, never()).notify(any(), eq("agent.results"), any());
    assertThat(runner.channelHealth().connected()).isTrue();
    assertThat(runner.channelHealth().registered()).isFalse();
  }

  @Test
  void connectionMaintenanceRunsAtLocalInterval() throws Exception {
    properties.setHeartbeatInterval(Duration.ofMillis(80));
    runner = newRunner();
    runner.run(null);
    runner.onConnected();
    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
    int tokenCallsBeforeWait = tokenClient.calls.get();

    long deadline = System.nanoTime() + Duration.ofSeconds(1).toNanos();
    while (tokenClient.calls.get() <= tokenCallsBeforeWait && System.nanoTime() < deadline) {
      Thread.sleep(20);
    }
    assertThat(tokenClient.calls.get()).isGreaterThan(tokenCallsBeforeWait);
    verify(client, never()).notify(any(), eq("agent.heartbeat"), any());
  }

  @Test
  void runFailsFastWhenDriverDeclarationValidationFails() {
    driver.declarationFailure =
        new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "invalid endpoint shape");

    assertThatThrownBy(() -> runner.run(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid endpoint shape");
    verify(client, never()).connect(any(), any());

    verify(client, never())
        .invoke(
            eq("agent.register"),
            any(),
            any());

  }

  @Test
  void runSkipsDeclarationValidationWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-x", "nosuchcat")));
    runner = newRunner();

    runner.run(null);

    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");
  }

  @Test
  void runFailsFastWhenInstancePreparationFails() {
    driver.preparationFailure =
        new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "instance pg-1 does not provide extension");

    assertThatThrownBy(() -> runner.run(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("does not provide extension");
    verify(client, never()).connect(any(), any());

    verify(client, never())
        .invoke(
            eq("agent.register"),
            any(),
            any());

  }

  @Test
  void runPreparesEachDeclaredInstanceExactlyOnce() throws Exception {
    runner.run(null);

    assertThat(driver.preparedInstances).containsExactly("inst-1");
    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");
  }

  @Test
  void runSkipsPreparationWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-x", "nosuchcat")));
    runner = newRunner();

    runner.run(null);

    assertThat(driver.preparedInstances).isEmpty();
    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");
  }

  @Test
  void onConnectedResendsRegisterWithDeclaredInstances() {
    driver.versions = List.of("17", "16");
    runner.onConnected();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).invoke(eq("agent.register"), params.capture(), eq(Duration.ofSeconds(30)));
    AgentMessages.RegisterRequest request = (AgentMessages.RegisterRequest) params.getValue();
    assertThat(request.instances()).hasSize(1);
    assertThat(request.instances().get(0).name()).isEqualTo("inst-1");
    assertThat(request.instances().get(0).category()).isEqualTo("testcat");
    assertThat(request.instances().get(0).capacity()).isEqualTo(5);
    assertThat(request.instances().get(0).supportedVersions())
        .as("register carries the local driver's static version metadata (design §4)")
        .containsExactly("17", "16");
    assertThat(request.instances().get(0).capabilities()).isEmpty();
    assertThat(request.pool().empty().enabled()).isFalse();
    assertThat(request.pool().initialized().enabled()).isFalse();
  }

  @Test
  void onConnectedReportsNullSupportedVersionsWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-x", "nosuchcat")));
    runner.onConnected();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).invoke(eq("agent.register"), params.capture(), eq(Duration.ofSeconds(30)));
    AgentMessages.RegisterRequest request = (AgentMessages.RegisterRequest) params.getValue();
    assertThat(request.instances().get(0).supportedVersions()).isNull();
  }

  @Test
  void onConnectedReportsUnconfirmedResultsAfterRegister() {
    List<AgentMessages.OpReport> unconfirmed =
        List.of(new AgentMessages.OpReport("op-1", "completed", "SUCCEEDED", "{\"ok\":true}"));
    when(executor.drainCompletedReports()).thenReturn(unconfirmed);
    runner.run(null);
    runner.onConnected();
    verify(client, never()).notify(any(), eq("agent.results"), any());

    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));

    var inOrder = inOrder(client);
    inOrder.verify(client).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));
    inOrder.verify(client).notify(any(), eq("agent.results"), eq(unconfirmed));
  }

  @Test
  void onConnectedSkipsResultsNotifyWhenTableEmpty() {
    runner.run(null);
    runner.onConnected();
    verify(client).invoke(eq("agent.register"), any(), eq(Duration.ofSeconds(30)));
    verify(client, never()).notify(any(), eq("agent.results"), any());

    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));

    assertThat(runner.channelHealth().registered()).isTrue();
    verify(client, never()).notify(any(), eq("agent.results"), any());
  }

  @Test
  void resultsSinkWiredToAgentResultsNotify() {
    acceptRegistration();
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<List<AgentMessages.OpReport>>> sinkCaptor =
        ArgumentCaptor.forClass(Consumer.class);
    verify(executor).resultsSink(sinkCaptor.capture());
    List<AgentMessages.OpReport> reports =
        List.of(new AgentMessages.OpReport("op-2", "completed", "FAILED", null));

    sinkCaptor.getValue().accept(reports);

    verify(client).notify(any(), eq("agent.results"), eq(reports));
  }

  @Test
  void resultsSinkSplitsOversizedBatchIntoSizeCheckedChunks() {
    acceptRegistration();
    when(client.maxMessageBytes()).thenReturn(260);
    when(client.notifySize(eq("agent.results"), any()))
        .thenAnswer(
            invocation -> {
              int size = ((List<?>) invocation.getArgument(1)).size();
              return size == 0 ? 50L : 50L + size * 100L + (size - 1);
            });
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<List<AgentMessages.OpReport>>> sinkCaptor =
        ArgumentCaptor.forClass(Consumer.class);
    verify(executor).resultsSink(sinkCaptor.capture());
    List<AgentMessages.OpReport> reports =
        List.of(
            new AgentMessages.OpReport("op-1", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-2", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-3", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-4", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-5", "completed", "SUCCEEDED", "{}"));

    sinkCaptor.getValue().accept(reports);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<AgentMessages.OpReport>> sent = ArgumentCaptor.forClass(List.class);
    verify(client, times(3)).notify(any(), eq("agent.results"), sent.capture());
    assertThat(sent.getAllValues()).extracting(List::size).containsExactly(2, 2, 1);
    assertThat(sent.getAllValues().stream().flatMap(List::stream).toList())
        .containsExactlyElementsOf(reports);
  }

  @Test
  void channelHealthFlipsOnConnectAndDestroy() throws Exception {
    assertThat(runner.channelHealth().connected()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
    assertThat(runner.channelHealth().agentVersion()).isEqualTo("0.11.5");

    runner.run(null);
    runner.onConnected();
    assertThat(runner.channelHealth().connected()).isTrue();
    assertThat(runner.channelHealth().registered()).isFalse();
    assertThat(runner.channelHealth().connectionsEstablished()).isEqualTo(1);

    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
    assertThat(runner.channelHealth().registered()).isTrue();
    runner.onConnected();
    assertThat(runner.channelHealth().connectionsEstablished()).isEqualTo(2);
    assertThat(runner.channelHealth().registered()).isFalse();

    runner.destroy();
    assertThat(runner.channelHealth().connected()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
  }

  @Test
  void heartbeatOnceReportsProbeOutcomePerInstance() {
    acceptRegistration();
    driver.nextHealth = InstanceHealth.up("ok", java.util.Set.of("ctx-1"));

    runner.heartbeatOnce(1, currentToken);

    AgentMessages.HeartbeatRequest sent = heartbeatPayload();
    assertThat(sent.instances().get(0).healthy()).isTrue();
    assertThat(sent.instances().get(0).discoveredContexts()).containsExactly("ctx-1");

    assertThat(sent.instances().get(0).detail()).isEqualTo("ok");
  }

  @Test
  void heartbeatOnceForwardsGaugesFromProbe() {
    acceptRegistration();
    driver.nextHealth = InstanceHealth.up("ok", java.util.Map.of("connections", 26L));

    runner.heartbeatOnce(1, currentToken);

    assertThat(heartbeatPayload().instances().get(0).gauges()).containsEntry("connections", 26L);
  }

  @Test
  void heartbeatOnceReportsDownWhenProbeSaysDown() {
    acceptRegistration();
    driver.nextHealth = InstanceHealth.down("SELECT 1 failed: Connection refused");

    runner.heartbeatOnce(1, currentToken);

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        heartbeatPayload().instances().get(0);
    assertThat(report.healthy()).isFalse();
    assertThat(report.discoveredContexts()).isNull();

    assertThat(report.detail()).isEqualTo("SELECT 1 failed: Connection refused");
  }

  @Test
  void heartbeatOnceReportsDownWhenProbeThrows() {
    acceptRegistration();
    driver.probeFailure = new IllegalStateException("probe boom");

    assertThatCode(() -> runner.heartbeatOnce(1, currentToken)).doesNotThrowAnyException();

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        heartbeatPayload().instances().get(0);
    assertThat(report.healthy()).isFalse();

    assertThat(report.detail()).isNull();
  }

  @Test
  void heartbeatOnceReportsDownWhenDriverMissing() {
    acceptRegistration();
    properties.setInstances(List.of(instance("inst-2", "nosuchcat")));

    runner.heartbeatOnce(1, currentToken);

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        heartbeatPayload().instances().get(0);
    assertThat(report.name()).isEqualTo("inst-2");
    assertThat(report.healthy()).isFalse();

    assertThat(report.detail()).isNull();
  }

  @Test
  void heartbeatScheduledAtConfiguredInterval() throws Exception {
    runner.run(null);
    runner.onConnected();

    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));

    awaitHeartbeatTick();
  }

  @Test
  void ensureConnectionRetriesConnectWithCurrentCredentials() {
    tokenClient.currentToken = "tok-2";

    runner.ensureConnection();

    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-2");
  }

  @Test
  void ensureConnectionDegradesWhenTokenUnavailable() {
    tokenClient.failure =
        new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, "login down");

    assertThatCode(() -> runner.ensureConnection())
        .as("保活轮 login 失败降级 warn（不抛——调度任务异常会终止周期），下轮重试")
        .doesNotThrowAnyException();
  }

  @Test
  void deriveWsUriTreatsNullControlPlaneUrlAsEmptyAndRejectsIt() {
    assertThatThrownBy(
            () ->
                ReflectionTestUtils.invokeMethod(
                    AgentConnectionRunner.class, "deriveWsUri", (Object) null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("must start with http:// or https://");
  }

  @Test
  void registerCarriesPoolDeclarationAndStopWithoutFailureIsNoOp() throws Exception {
    var pool = new AgentInstanceProperties.Instance.PoolDeclaration();
    pool.setCapacity(3);
    var group = new AgentInstanceProperties.Instance.WarmupGroup();
    group.setSchemaSuffix("app");
    group.setCreateSchemaPrivilege(true);
    group.setCount(3);
    pool.setWarmup(List.of(group));
    properties.getInstances().get(0).setPool(pool);
    properties.getInstances().get(0).setPoolEndpoint("jdbc:postgresql://pooler:6432/db");
    acceptRegistration();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).invoke(eq("agent.register"), params.capture(), any());
    var declared = ((AgentMessages.RegisterRequest) params.getValue()).instances().get(0);
    assertThat(declared.pool().capacity()).isEqualTo(3);
    assertThat(declared.pool().warmup()).hasSize(1);
    assertThat(declared.pool().warmup().get(0).schemaSuffix()).isEqualTo("app");
    assertThat(declared.poolEndpoint()).isEqualTo("jdbc:postgresql://pooler:6432/db");
    ReflectionTestUtils.invokeMethod(runner, "stopChannel", 1, currentToken, null);
  }

  @Test
  void heartbeatNotifyFailureIsSwallowed() throws Exception {
    acceptRegistration();
    doThrow(new IllegalStateException("notify failed"))
        .when(client)
        .notify(any(), eq("agent.heartbeat"), any());
    assertThatCode(() -> runner.heartbeatOnce(1, currentToken)).doesNotThrowAnyException();
  }

  @Test
  void wsUriDerivation() throws Exception {
    assertWsUri("http://kailash:18080", "ws://kailash:18080/api/internal/dataplane/agent-ws");
    assertWsUri(
        "https://saas.example.com/", "wss://saas.example.com/api/internal/dataplane/agent-ws");

    properties.setControlPlaneUrl("kailash:18080");
    assertThatThrownBy(this::newRunner)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("agent.control-plane-url");
  }

  @Test
  void destroyWithoutRunIsSafe() {
    assertThatCode(() -> runner.destroy()).doesNotThrowAnyException();
  }

  @Test
  void stoppedChannelIgnoresLaterConnectNotifications() {
    runner.run(null);
    runner.onConnected();
    registerFuture.complete(registerRejected(409));
    clearInvocations(client);

    runner.onConnected();

    verify(client, never()).invoke(eq("agent.register"), any(), any());
    assertThat(runner.channelHealth().stopped()).isTrue();
  }

  @Test
  void registerSendStopsWhenConnectionChangesAfterStateAcceptance() {
    runner.run(null);
    AtomicInteger connections = mock(AtomicInteger.class);
    when(connections.incrementAndGet())
        .thenAnswer(
            invocation -> {
              runner.onDisconnected();
              return 1;
            });
    ReflectionTestUtils.setField(runner, "connectionsEstablished", connections);

    runner.onConnected();

    verify(client, never()).invoke(eq("agent.register"), any(), any());
    assertThat(runner.channelHealth().connected()).isFalse();
  }

  @Test
  void staleRetryableResultDoesNotDisconnectNewConnection() {
    runner.run(null);
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> stale = registerFuture;
    runner.onDisconnected();
    currentToken = new Object();
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> current = registerFuture;
    clearInvocations(client);

    stale.completeExceptionally(new JsonRpcException(IjsonrpcErrorCode.INVOKE_TIMEOUT, "timeout"));

    verify(client, never()).disconnect();
    assertThat(current).isNotDone();
    assertThat(runner.channelHealth().connected()).isTrue();
  }

  @Test
  void staleTerminalResultDoesNotStopNewConnection() {
    runner.run(null);
    runner.onConnected();
    CompletableFuture<JsonRpcResponse> stale = registerFuture;
    runner.onDisconnected();
    currentToken = new Object();
    runner.onConnected();

    stale.complete(registerRejected(409));

    assertThat(runner.channelHealth().stopped()).isFalse();
    assertThat(runner.channelHealth().connected()).isTrue();
    verify(client, never()).shutdown();
  }

  @Test
  void nullRegisterResponseStopsChannel() {
    runner.onConnected();

    registerFuture.complete(null);

    assertThat(runner.channelHealth().stopped()).isTrue();
    assertThat(runner.channelHealth().rejectMessageKey()).isEqualTo("invalid_register_response");
    verify(client).shutdown();
  }

  @Test
  void duplicateHeartbeatReservationDoesNotReplaceInstalledTask() {
    acceptRegistration();
    ScheduledFuture<?> installed = heartbeatTask().future();

    ReflectionTestUtils.invokeMethod(runner, "scheduleHeartbeat", 1, currentToken, 1L);

    assertThat((Object) heartbeatTask().future()).isSameAs(installed);
    assertThat(installed.isCancelled()).isFalse();
  }

  @Test
  void disconnectDuringHeartbeatSchedulingCancelsNewTask() {
    runner.run(null);
    runner.onConnected();
    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
    runner.onDisconnected();
    currentToken = new Object();
    runner.onConnected();
    ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
    ScheduledFuture<?> future = mock(ScheduledFuture.class);
    when(scheduler.scheduleAtFixedRate(
            any(Runnable.class), eq(1_000L), eq(1_000L), eq(TimeUnit.MILLISECONDS)))
        .thenAnswer(
            invocation -> {
              runner.onDisconnected();
              return future;
            });
    ReflectionTestUtils.setField(runner, "scheduler", scheduler);

    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));

    verify(future).cancel(false);
    assertThat(runner.channelHealth().connected()).isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
  }

  @Test
  void olderHeartbeatInstallReplacesOnlyOlderInstalledTask() {
    ScheduledFuture<?> firstFuture = mock(ScheduledFuture.class);
    ScheduledFuture<?> secondFuture = mock(ScheduledFuture.class);
    AgentConnectionRunner.HeartbeatTask first =
        new AgentConnectionRunner.HeartbeatTask(1, currentToken, firstFuture);
    AgentConnectionRunner.HeartbeatTask second =
        new AgentConnectionRunner.HeartbeatTask(2, currentToken, secondFuture);
    ReflectionTestUtils.setField(
        runner,
        "registration",
        new AtomicReference<>(
            new AgentConnectionRunner.RegistrationState(
                2, true, true, false, false, 2, currentToken)));
    heartbeatTaskReference().set(first);

    runner.installHeartbeatTask(second);
    runner.installHeartbeatTask(second);
    runner.installHeartbeatTask(first);

    verify(firstFuture, atLeastOnce()).cancel(false);
    verify(secondFuture, never()).cancel(false);
    assertThat(heartbeatTask()).isSameAs(second);
  }

  @Test
  void disconnectBeforeChunkFlushDropsRemainingResults() {
    acceptRegistration();
    when(client.maxMessageBytes())
        .thenAnswer(
            invocation -> {
              runner.onDisconnected();
              return 15;
            });
    when(client.notifySize(eq("agent.results"), any())).thenReturn(10L, 20L, 20L);

    runner.sendResults(
        1,
        currentToken,
        List.of(
            new AgentMessages.OpReport("op-1", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-2", "completed", "SUCCEEDED", "{}")));

    verify(client, never()).notify(any(), eq("agent.results"), any());
  }

  @Test
  void disconnectDuringChunkFlushDropsFinalChunk() {
    acceptRegistration();
    when(client.maxMessageBytes()).thenReturn(15);
    when(client.notifySize(eq("agent.results"), any())).thenReturn(10L, 20L, 20L, 20L);
    doAnswer(
            invocation -> {
              runner.onDisconnected();
              return null;
            })
        .when(client)
        .notify(any(), eq("agent.results"), any());

    runner.sendResults(
        1,
        currentToken,
        List.of(
            new AgentMessages.OpReport("op-1", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-2", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-3", "completed", "SUCCEEDED", "{}")));

    verify(client).notify(any(), eq("agent.results"), any());
    assertThat(runner.channelHealth().connected()).isFalse();
  }

  private AgentConnectionRunner.HeartbeatTask heartbeatTask() {
    return heartbeatTaskReference().get();
  }

  @SuppressWarnings("unchecked")
  private AtomicReference<AgentConnectionRunner.HeartbeatTask> heartbeatTaskReference() {
    return (AtomicReference<AgentConnectionRunner.HeartbeatTask>)
        ReflectionTestUtils.getField(runner, "heartbeatTask");
  }

  private static BuildProperties buildProperties(String version) {
    java.util.Properties values = new java.util.Properties();
    values.setProperty("version", version);
    return new BuildProperties(values);
  }

  private void stubRegister() {
    when(client.invoke(eq("agent.register"), any(), any()))
        .thenAnswer(
            invocation -> {
              registerFuture = new CompletableFuture<>();
              return registerFuture;
            });
  }

  private static Map<String, Object> registerResult(String engineVersion, Object intervalSeconds) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("engineVersion", engineVersion);
    result.put("heartbeatIntervalSeconds", intervalSeconds);
    return result;
  }

  private static JsonRpcResponse registerRejected(int httpStatus) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("httpStatus", httpStatus);
    data.put("messageKey", "kailash.slot.instance_agent_mismatch");
    data.put("message", "instance owned by another agent");
    return JsonRpcResponse.failure(
        1, new JsonRpcError(JsonRpcError.APPLICATION_ERROR, "register rejected", data));
  }

  private static Instance instance(String name, String category) {
    Instance instance = new Instance();
    instance.setName(name);
    instance.setCategory(category);
    instance.setEndpoint(name + ":5432");
    instance.setCapacity(5);
    return instance;
  }

  private void acceptRegistration() {
    runner.run(null);
    runner.onConnected();
    registerFuture.complete(JsonRpcResponse.success(1, registerResult("1.2.3", 1)));
  }

  private AgentConnectionRunner newRunner() {
    stubRegister();
    return new AgentConnectionRunner(
        properties,
        new LocalAgentInstanceCatalog(properties),
        new AgentDriverRegistry(List.of(driver)),
        executor,
        tokenClient,
        client,
        buildProperties("0.11.5"));
  }

  private void assertWsUri(String controlPlaneUrl, String expectedWsUri) throws Exception {
    properties.setControlPlaneUrl(controlPlaneUrl);
    tokenClient = new FakeTokenClient("tok-1");
    JsonRpcClient freshClient = mock(JsonRpcClient.class);
    AgentConnectionRunner derived =
        new AgentConnectionRunner(
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            executor,
            tokenClient,
            freshClient,
            buildProperties("0.11.5"));
    derived.run(null);
    verify(freshClient).connect(URI.create(expectedWsUri), "Bearer tok-1");
    derived.destroy();
  }

  private AgentMessages.HeartbeatRequest heartbeatPayload() {
    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).notify(any(), eq("agent.heartbeat"), params.capture());
    return (AgentMessages.HeartbeatRequest) params.getValue();
  }

  private static ListAppender<ILoggingEvent> attachRunnerLogAppender() {
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    ((Logger) LoggerFactory.getLogger(AgentConnectionRunner.class)).addAppender(appender);
    return appender;
  }

  private static void detachRunnerLogAppender(ListAppender<ILoggingEvent> appender) {
    ((Logger) LoggerFactory.getLogger(AgentConnectionRunner.class)).detachAppender(appender);
    appender.stop();
  }

  private void awaitHeartbeatTick() throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5_000;
    while (System.currentTimeMillis() < deadline) {
      try {
        verify(client, atLeastOnce()).notify(any(), eq("agent.heartbeat"), any());
        return;
      } catch (AssertionError notYet) {
        Thread.sleep(20);
      }
    }

    verify(client, atLeastOnce()).notify(any(), eq("agent.heartbeat"), any());
  }

  static class FakeTokenClient extends AgentTokenClient {

    String currentToken;
    final AtomicInteger calls = new AtomicInteger();
    RuntimeException failure;

    FakeTokenClient(String initialToken) {
      super("http://localhost:1", "agent-1", "pw", Duration.ofSeconds(1));
      this.currentToken = initialToken;
    }

    @Override
    public String authorizationHeader() {
      calls.incrementAndGet();
      if (failure != null) {
        throw failure;
      }
      return "Bearer " + currentToken;
    }
  }

  static class ProbeDriver implements SlotDriver {

    InstanceHealth nextHealth = InstanceHealth.up("ok");
    RuntimeException probeFailure;
    RuntimeException declarationFailure;

    final List<String> preparedInstances = new java.util.ArrayList<>();

    RuntimeException preparationFailure;
    List<String> versions = List.of();

    @Override
    public void validateInstanceDeclaration(InstanceHandle instance) {
      if (declarationFailure != null) {
        throw declarationFailure;
      }
    }

    @Override
    public void prepareInstance(InstanceHandle instance) {
      preparedInstances.add(instance.name());
      if (preparationFailure != null) {
        throw preparationFailure;
      }
    }

    @Override
    public String categoryId() {
      return "testcat";
    }

    @Override
    public List<String> supportedVersions() {
      return versions;
    }

    @Override
    public boolean requiresInstances() {
      return true;
    }

    @Override
    public boolean requiresAdminCredentials() {
      return true;
    }

    @Override
    public int maxCapacity() {
      return 10;
    }

    @Override
    public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
      return OptionalInt.empty();
    }

    @Override
    public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      if (probeFailure != null) {
        throw probeFailure;
      }
      return nextHealth;
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public AcquireResult acquireWithSnapshot(
        ShellRequest req, SeedPayload payload, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void deprovision(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public String snapshot(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }
  }
}
