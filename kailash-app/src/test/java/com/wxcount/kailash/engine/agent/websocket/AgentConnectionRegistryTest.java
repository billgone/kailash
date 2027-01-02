/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.websocket;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.ijsonrpc.JsonRpcCallListener;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.ijsonrpc.JsonRpcServerHandler;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import com.wxcount.kailash.engine.agent.facade.AgentReconcileFacade;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.engine.slot.facade.CredentialGroupFacade;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import jakarta.validation.Validation;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentConnectionRegistryTest {

  private static final String AGENT_ID = "agent-a";

  private final JsonRpcServer jsonRpcServer = mock(JsonRpcServer.class);
  private final AgentRegistryFacade agentRegistryFacade = mock(AgentRegistryFacade.class);
  private final AgentReconcileFacade agentReconcileFacade = mock(AgentReconcileFacade.class);
  private final AgentMetricsFacade agentMetricsFacade = mock(AgentMetricsFacade.class);
  private final CredentialGroupFacade credentialGroupFacade = mock(CredentialGroupFacade.class);
  private final ExecutorService credentialGroupCallExecutor = mock(ExecutorService.class);

  private final AtomicReference<JsonRpcCallListener> callSlot = new AtomicReference<>();
  private final AtomicReference<BiConsumer<String, JsonRpcRequest>> notifySlot =
      new AtomicReference<>();
  private final AtomicReference<BiConsumer<String, CloseStatus>> disconnectSlot =
      new AtomicReference<>();
  private final AtomicReference<com.wxcount.ijsonrpc.LateResultListener> lateResultSlot =
      new AtomicReference<>();
  private final AgentConnectionRegistry registry;

  AgentConnectionRegistryTest() {

    doAnswer(
            invocation -> {
              callSlot.set(invocation.getArgument(0));
              return null;
            })
        .when(jsonRpcServer)
        .onCall(any());
    doAnswer(
            invocation -> {
              notifySlot.set(invocation.getArgument(0));
              return null;
            })
        .when(jsonRpcServer)
        .onNotify(any());
    doAnswer(
            invocation -> {
              disconnectSlot.set(invocation.getArgument(0));
              return null;
            })
        .when(jsonRpcServer)
        .onDisconnect(any());
    doAnswer(
            invocation -> {
              lateResultSlot.set(invocation.getArgument(0));
              return null;
            })
        .when(jsonRpcServer)
        .setLateResultHandler(any());
    registry =
        new AgentConnectionRegistry(
            jsonRpcServer,
            agentRegistryFacade,
            agentReconcileFacade,
            agentMetricsFacade,
            credentialGroupFacade,
            credentialGroupCallExecutor,

            JsonMapper.builder()
                .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build(),
            Validation.buildDefaultValidatorFactory().getValidator());
  }

  @AfterEach
  void clearThreadContext() {
    AuthContext.clear();
  }

  private WebSocketHandler observingHandler() {
    JsonRpcServerHandler delegate = mock(JsonRpcServerHandler.class);
    when(jsonRpcServer.handler()).thenReturn(delegate);
    return registry.observingHandler();
  }

  private WebSocketSession openSession(String key) {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getAttributes())
        .thenReturn(new HashMap<>(Map.of(JsonRpcServerHandler.ATTR_CONNECTION_KEY, key)));
    when(session.getId()).thenReturn("session-" + key);
    when(session.isOpen()).thenReturn(true);
    return session;
  }

  private WebSocketSession establishedSession(String key) throws Exception {
    WebSocketSession session = openSession(key);
    observingHandler().afterConnectionEstablished(session);
    return session;
  }

  private void connectionClosed(WebSocketSession session) throws Exception {
    observingHandler().afterConnectionClosed(session, CloseStatus.NORMAL);
  }

  @Test
  void handleTransportError_removesConnectionAndForwards() throws Exception {
    WebSocketSession session = establishedSession(AGENT_ID);
    assertThat(registry.isConnected(AGENT_ID)).isTrue();

    observingHandler().handleTransportError(session, new RuntimeException("conn reset"));

    assertThat(registry.isConnected(AGENT_ID)).as("传输错误后摘登记").isFalse();
  }

  @Test
  void established_withoutConnectionKey_skipsRegistration() throws Exception {
    observingHandler().afterConnectionEstablished(keylessSession());

    assertThat(registry.connectedAgentIds()).isEmpty();
  }

  @Test
  void established_withBlankKey_skipsRegistration() throws Exception {
    WebSocketSession blank = openSession(" ");
    observingHandler().afterConnectionEstablished(blank);

    assertThat(registry.connectedAgentIds()).isEmpty();
  }

  @Test
  void closed_withoutConnectionKey_noOp() throws Exception {
    observingHandler().afterConnectionClosed(keylessSession(), CloseStatus.GOING_AWAY);

    assertThat(registry.connectedAgentIds()).isEmpty();
  }

  @Test
  void disconnect_nullReason_doesNotThrow() throws Exception {
    establishedSession(AGENT_ID);

    assertThatCode(() -> registry.disconnect(AGENT_ID, null)).doesNotThrowAnyException();
  }

  private WebSocketSession keylessSession() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getAttributes()).thenReturn(new HashMap<>());
    when(session.getId()).thenReturn("session-keyless");
    when(session.isOpen()).thenReturn(true);
    return session;
  }

  private void notify(String method, Object params) {
    notifySlot.get().accept(AGENT_ID, JsonRpcRequest.notify(method, params));
  }

  private CompletableFuture<JsonRpcResponse> call(
      String method, Object params, WebSocketSession session) {
    return callSlot.get().onCall(AGENT_ID, session, JsonRpcRequest.call(method, params, 1L));
  }

  private static String rejectionMessage(JsonRpcResponse response) {
    return (String) ((Map<?, ?>) response.error().data()).get("message");
  }

  private static ListAppender<ILoggingEvent> attachAppender() {
    Logger logger = (Logger) LoggerFactory.getLogger(AgentConnectionRegistry.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    return appender;
  }

  private static void detachAppender(ListAppender<ILoggingEvent> appender) {
    ((Logger) LoggerFactory.getLogger(AgentConnectionRegistry.class)).detachAppender(appender);
    appender.stop();
  }

  private static List<ILoggingEvent> errorEvents(ListAppender<ILoggingEvent> appender) {
    return appender.list.stream().filter(event -> event.getLevel() == Level.ERROR).toList();
  }

  private static AuthContext.CurrentUser agentPrincipal() {
    return new AuthContext.CurrentUser("uid-1", AGENT_ID, UserRole.AGENT, null);
  }

  private static Map<String, Object> registerParams() {
    return Map.of(
        "agentVersion",
        "0.0.1",
        "instances",
        List.of(
            Map.of(
                "name", "pg-1",
                "category", "postgresql",
                "endpoint", "jdbc:fake://pg-1",
                "capacity", 5)));
  }

  private static Map<String, Object> heartbeatParams() {
    return Map.of(
        "instances", List.of(Map.of("name", "pg-1", "category", "postgresql", "healthy", true)));
  }

  private static Map<String, Object> instanceSpec() {
    return new HashMap<>(
        Map.of(
            "name", "pg-1",
            "category", "postgresql",
            "endpoint", "jdbc:fake://pg-1",
            "capacity", 5));
  }

  @Test
  void isConnected_requiresEstablishedSessionNotHandshakeIdentity() throws Exception {
    registry.principalConnected(agentPrincipal());

    assertThat(registry.isConnected(AGENT_ID)).as("握手登记≠在线").isFalse();
    assertThat(registry.connectedAgentIds()).isEmpty();

    WebSocketSession session = establishedSession(AGENT_ID);
    assertThat(registry.isConnected(AGENT_ID)).as("真实 session 建立=在线").isTrue();
    assertThat(registry.connectedAgentIds()).containsExactly(AGENT_ID);

    connectionClosed(session);
    assertThat(registry.isConnected(AGENT_ID)).as("close 后摘登记").isFalse();
  }

  @Test
  void repeatedPrincipalRegistrationKeepsEstablishedSession() throws Exception {
    registry.principalConnected(agentPrincipal());
    establishedSession(AGENT_ID);

    registry.principalConnected(
        new AuthContext.CurrentUser(AGENT_ID, AGENT_ID, UserRole.AGENT, null));

    assertThat(registry.isConnected(AGENT_ID)).isTrue();
    assertThat(registry.connectedAgentIds()).containsExactly(AGENT_ID);
  }

  @Test
  void isConnected_falseWhenSessionNoLongerOpen() throws Exception {
    WebSocketSession session = establishedSession(AGENT_ID);
    when(session.isOpen()).thenReturn(false);

    assertThat(registry.isConnected(AGENT_ID)).isFalse();
    assertThat(registry.connectedAgentIds()).isEmpty();
  }

  @Test
  void supersededSessionClose_keepsCurrentConnection() throws Exception {
    WebSocketHandler observing = observingHandler();

    WebSocketSession oldSession = openSession(AGENT_ID);
    WebSocketSession newSession = openSession(AGENT_ID);
    observing.afterConnectionEstablished(oldSession);
    observing.afterConnectionEstablished(newSession);

    observing.afterConnectionClosed(oldSession, CloseStatus.GOING_AWAY);
    assertThat(registry.isConnected(AGENT_ID)).as("旧 session 迟到 close 不得摘新连接").isTrue();

    verify(agentMetricsFacade, never()).onAgentDisconnected(AGENT_ID);

    observing.afterConnectionClosed(newSession, CloseStatus.NORMAL);
    assertThat(registry.isConnected(AGENT_ID)).isFalse();

    disconnectSlot.get().accept(AGENT_ID, CloseStatus.NORMAL);
    verify(agentMetricsFacade).onAgentDisconnected(AGENT_ID);
  }

  @Test
  void handshakeFailedCleanup_isConditionalOnLiveSession() throws Exception {

    registry.principalConnected(agentPrincipal());
    registry.principalHandshakeFailed(AGENT_ID);
    assertThat(registry.isConnected(AGENT_ID)).isFalse();

    WebSocketSession session = establishedSession(AGENT_ID);
    registry.principalHandshakeFailed(AGENT_ID);
    assertThat(registry.isConnected(AGENT_ID)).as("活连接不受并行握手失败影响").isTrue();
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void disconnect_closesLiveSessionWithPolicyViolation() throws Exception {
    WebSocketSession session = establishedSession(AGENT_ID);

    registry.disconnect(AGENT_ID, "password changed");

    ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
    verify(session).close(status.capture());
    assertThat(status.getValue().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    assertThat(status.getValue().getReason()).contains("password changed");

    connectionClosed(session);
    assertThat(registry.isConnected(AGENT_ID)).isFalse();
  }

  @Test
  void disconnect_truncatesOverlongReason() throws Exception {
    WebSocketSession session = establishedSession(AGENT_ID);
    String longReason = "r".repeat(500);

    registry.disconnect(AGENT_ID, longReason);

    ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
    verify(session).close(status.capture());
    assertThat(status.getValue().getReason()).hasSize(120);
  }

  @Test
  void disconnect_withoutLiveSession_isNoop() {
    registry.principalConnected(agentPrincipal());

    registry.disconnect(AGENT_ID, "password changed");

    verifyNoInteractions(agentRegistryFacade);
    assertThat(registry.isConnected(AGENT_ID)).isFalse();
  }

  @Test
  void heartbeatWithInvalidIdentity_disconnectsAndSkipsHeartbeat() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    when(agentRegistryFacade.isAgentIdentityValid(agentPrincipal())).thenReturn(false);

    notify("agent.heartbeat", heartbeatParams());

    verify(agentRegistryFacade, never()).heartbeat(any(), any());
    ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
    verify(session).close(status.capture());
    assertThat(status.getValue().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
  }

  @Test
  void heartbeatWithValidIdentity_dispatchesHeartbeat() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    when(agentRegistryFacade.isAgentIdentityValid(agentPrincipal())).thenReturn(true);

    notify("agent.heartbeat", heartbeatParams());

    verify(agentRegistryFacade).heartbeat(eq(agentPrincipal()), any());
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void registerAccepted_returnsResponseAndTriggersFollowUps() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    AgentMessages.RegisterResponse expected = new AgentMessages.RegisterResponse("1.2.3", 10);
    when(agentRegistryFacade.register(any(), any())).thenReturn(expected);

    JsonRpcResponse response = call("agent.register", registerParams(), session).join();

    assertThat(response.error()).isNull();
    assertThat(response.result()).isEqualTo(expected);
    verify(agentMetricsFacade).onAgentRegistered(AGENT_ID);
    verify(agentReconcileFacade).reconcileOnReconnect(AGENT_ID);
    verify(session, never()).close(any(CloseStatus.class));
    assertThat(registry.closeRejectedConnections(Instant.now().plusSeconds(30))).isZero();
  }

  @Test
  void registerCommittedAfterDisconnectReappliesAgentDownAndSkipsFollowUps() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    AgentMessages.RegisterResponse committed = new AgentMessages.RegisterResponse("1.2.3", 10);
    when(agentRegistryFacade.register(any(), any()))
        .thenAnswer(
            invocation -> {

              connectionClosed(session);
              return committed;
            });

    JsonRpcResponse response = call("agent.register", registerParams(), session).join();

    assertThat(response.error()).isNull();
    assertThat(response.result()).isEqualTo(committed);

    verify(agentRegistryFacade)
        .applyAgentDownIfStillDisconnected(
            eq(AGENT_ID), contains("register committed after disconnect"), any());
    verify(agentMetricsFacade, never()).onAgentRegistered(anyString());
    verify(agentReconcileFacade, never()).reconcileOnReconnect(anyString());
  }

  @Test
  void registerCommittedAfterSupersedeKeepsNewConnectionHealthy() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession oldSession = establishedSession(AGENT_ID);
    AtomicReference<WebSocketSession> successor = new AtomicReference<>();
    when(agentRegistryFacade.register(any(), any()))
        .thenAnswer(
            invocation -> {

              observingHandler().afterConnectionClosed(oldSession, CloseStatus.GOING_AWAY);
              successor.set(establishedSession(AGENT_ID));
              return new AgentMessages.RegisterResponse("1.2.3", 10);
            });

    call("agent.register", registerParams(), oldSession).join();

    assertThat(successor.get()).isNotNull();
    verify(agentRegistryFacade, never())
        .applyAgentDownIfStillDisconnected(
            eq(AGENT_ID), contains("register committed after disconnect"), any());

    verify(agentMetricsFacade).onAgentRegistered(AGENT_ID);
    verify(agentReconcileFacade).reconcileOnReconnect(AGENT_ID);
  }

  @Test
  void registerCommittedAfterDisconnectRechecksConnectionUnderFacadeLock() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    AtomicReference<Boolean> decidedUnderLock = new AtomicReference<>();
    when(agentRegistryFacade.register(any(), any()))
        .thenAnswer(
            invocation -> {
              connectionClosed(session);
              return new AgentMessages.RegisterResponse("1.2.3", 10);
            });
    doAnswer(
            invocation -> {

              establishedSession(AGENT_ID);
              BooleanSupplier stillDisconnected = invocation.getArgument(2);
              decidedUnderLock.set(stillDisconnected.getAsBoolean());
              return null;
            })
        .when(agentRegistryFacade)
        .applyAgentDownIfStillDisconnected(any(), any(), any());

    call("agent.register", registerParams(), session).join();

    assertThat(decidedUnderLock.get()).isFalse();
  }

  @Test
  void registerCommittedAfterDisconnectCompensationFailureIsLoggedNotEscalated() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    doThrow(new IllegalStateException("meta db unreachable"))
        .when(agentRegistryFacade)
        .applyAgentDownIfStillDisconnected(
            eq(AGENT_ID), contains("register committed after disconnect"), any());
    when(agentRegistryFacade.register(any(), any()))
        .thenAnswer(
            invocation -> {
              connectionClosed(session);
              return new AgentMessages.RegisterResponse("1.2.3", 10);
            });
    ListAppender<ILoggingEvent> logs = attachAppender();
    try {
      JsonRpcResponse response = call("agent.register", registerParams(), session).join();

      assertThat(response.error()).isNull();
      assertThat(response.result()).isEqualTo(new AgentMessages.RegisterResponse("1.2.3", 10));
      assertThat(
              logs.list.stream()
                  .filter(event -> event.getLevel() == Level.ERROR)
                  .map(ILoggingEvent::getFormattedMessage)
                  .toList())
          .anySatisfy(
              message ->
                  assertThat(message)
                      .contains("register committed after disconnect")
                      .contains("agentId=" + AGENT_ID));
    } finally {
      detachAppender(logs);
    }
  }

  @Test
  void registerMetricsHookFailure_keepsSuccessResponseAndStillReconciles() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    AgentMessages.RegisterResponse committed = new AgentMessages.RegisterResponse("1.2.3", 10);
    when(agentRegistryFacade.register(any(), any())).thenReturn(committed);
    doThrow(new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "metrics hook blew up"))
        .when(agentMetricsFacade)
        .onAgentRegistered(AGENT_ID);
    ListAppender<ILoggingEvent> appender = attachAppender();

    JsonRpcResponse response;
    try {
      response = call("agent.register", registerParams(), session).join();
    } finally {
      detachAppender(appender);
    }

    assertThat(response.error()).isNull();
    assertThat(response.result()).isEqualTo(committed);
    assertThat(registry.closeRejectedConnections(Instant.now().plusSeconds(30))).isZero();
    verify(session, never()).close(any(CloseStatus.class));
    verify(agentReconcileFacade).reconcileOnReconnect(AGENT_ID);
    assertThat(errorEvents(appender))
        .singleElement()
        .satisfies(
            event ->
                assertThat(event.getFormattedMessage())
                    .contains("agentId=" + AGENT_ID)
                    .contains("metrics"));
  }

  @Test
  void registerReconcileFailure_keepsSuccessResponse() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    AgentMessages.RegisterResponse committed = new AgentMessages.RegisterResponse("1.2.3", 10);
    when(agentRegistryFacade.register(any(), any())).thenReturn(committed);
    doThrow(new RejectedExecutionException("reconcile executor already shut down"))
        .when(agentReconcileFacade)
        .reconcileOnReconnect(AGENT_ID);
    ListAppender<ILoggingEvent> appender = attachAppender();

    JsonRpcResponse response;
    try {
      response = call("agent.register", registerParams(), session).join();
    } finally {
      detachAppender(appender);
    }

    assertThat(response.error()).isNull();
    assertThat(response.result()).isEqualTo(committed);
    verify(agentMetricsFacade).onAgentRegistered(AGENT_ID);
    assertThat(registry.closeRejectedConnections(Instant.now().plusSeconds(30))).isZero();
    assertThat(errorEvents(appender))
        .singleElement()
        .satisfies(
            event ->
                assertThat(event.getFormattedMessage())
                    .contains("agentId=" + AGENT_ID)
                    .contains("reconcile"));
  }

  @Test
  void registerRejected_returnsStructuredErrorAndClosesLater() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    ConflictException rejection =
        new ConflictException(
            SlotErrorCode.INSTANCE_AGENT_MISMATCH, "instance pg-1 belongs to agent-b");
    when(agentRegistryFacade.register(any(), any())).thenThrow(rejection);
    Instant now = Instant.now();

    JsonRpcResponse response = call("agent.register", registerParams(), session).join();

    assertThat(response.error().code()).isEqualTo(-32000);
    assertThat(response.error().data())
        .isInstanceOf(Map.class)
        .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
        .containsEntry("httpStatus", 409)
        .containsEntry("messageKey", SlotErrorCode.INSTANCE_AGENT_MISMATCH.messageKey())
        .containsEntry("message", rejection.getMessage());
    verify(agentMetricsFacade, never()).onAgentRegistered(anyString());
    verify(agentReconcileFacade, never()).reconcileOnReconnect(anyString());
    verify(session, never()).close(any(CloseStatus.class));
    assertThat(registry.closeRejectedConnections(now.plusSeconds(4))).isZero();
    assertThat(registry.closeRejectedConnections(now.plusSeconds(6))).isEqualTo(1);
    ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
    verify(session).close(status.capture());
    assertThat(status.getValue().getCode()).isEqualTo(1008);
    assertThat(status.getValue().getReason()).isEqualTo("register rejected");
  }

  @Test
  void registerSuccessOnRejectedSessionCancelsPendingClose() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    when(agentRegistryFacade.register(any(), any()))
        .thenThrow(
            new ConflictException(SlotErrorCode.INSTANCE_AGENT_MISMATCH, "first try rejected"))
        .thenReturn(new AgentMessages.RegisterResponse("1.2.3", 10))
        .thenThrow(
            new ConflictException(SlotErrorCode.INSTANCE_AGENT_MISMATCH, "third try rejected"));
    call("agent.register", registerParams(), session).join();

    JsonRpcResponse accepted = call("agent.register", registerParams(), session).join();

    assertThat(accepted.error()).isNull();
    assertThat(registry.closeRejectedConnections(Instant.now().plusSeconds(6))).isZero();
    verify(session, never()).close(any(CloseStatus.class));

    JsonRpcResponse rejectedAgain = call("agent.register", registerParams(), session).join();
    assertThat(rejectedAgain.error().data())
        .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
        .containsEntry("httpStatus", 409);
    assertThat(registry.closeRejectedConnections(Instant.now().plusSeconds(6))).isEqualTo(1);
  }

  @Test
  void registerTechnicalRejectionDoesNotScheduleConnectionClose() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    when(agentRegistryFacade.register(any(), any()))
        .thenThrow(new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, "down"));

    JsonRpcResponse response = call("agent.register", registerParams(), session).join();

    assertThat(response.error().data())
        .isInstanceOf(Map.class)
        .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
        .containsEntry("httpStatus", 503);
    assertThat(registry.closeRejectedConnections(Instant.now().plusSeconds(30))).isZero();
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void rejectedSessionCloseFailureIsContained() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    when(agentRegistryFacade.register(any(), any()))
        .thenThrow(new ConflictException(SlotErrorCode.INSTANCE_AGENT_MISMATCH, "owned"));
    call("agent.register", registerParams(), session).join();
    doThrow(new RuntimeException("close failed")).when(session).close(any(CloseStatus.class));

    assertThatCode(() -> registry.closeRejectedConnections(Instant.now().plusSeconds(30)))
        .doesNotThrowAnyException();
  }

  @Test
  void registerMalformed_returns400WithoutCallingFacade() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    Map<String, Object> unknownKey = new HashMap<>(registerParams());
    unknownKey.put("idempotencyKey", "misplaced-stray");
    Instant now = Instant.now();

    for (Map<String, Object> params : List.<Map<String, Object>>of(Map.of(), unknownKey)) {
      JsonRpcResponse response = call("agent.register", params, session).join();
      assertThat(response.error().code()).isEqualTo(-32000);
      assertThat(response.error().data())
          .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
          .containsEntry("httpStatus", 400);
      verify(session, never()).close(any(CloseStatus.class));
    }
    verifyNoInteractions(agentRegistryFacade);
    assertThat(registry.closeRejectedConnections(now.plusSeconds(4))).isZero();
    assertThat(registry.closeRejectedConnections(now.plusSeconds(6))).isEqualTo(2);
    ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
    verify(session, org.mockito.Mockito.times(2)).close(status.capture());
    assertThat(status.getAllValues())
        .allSatisfy(value -> assertThat(value.getCode()).isEqualTo(1008));
  }

  @Test
  void registerUnknownKey_messageNamesFieldAndValidFields() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    Map<String, Object> params = new HashMap<>(registerParams());
    params.put("idempotencyKey", "misplaced-stray");

    JsonRpcResponse response = call("agent.register", params, session).join();

    String expected =
        "unknown field \"idempotencyKey\" (valid fields: agentVersion, instances, pool)";
    assertThat(response.error().message()).isEqualTo(expected);
    assertThat(rejectionMessage(response)).isEqualTo(expected);
  }

  @Test
  void registerNestedUnknownKey_listsNestedRecordFieldsAndOmitsValue() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    Map<String, Object> spec = instanceSpec();
    spec.put("adminPassword", "should-not-be-here");
    Map<String, Object> params = new HashMap<>(registerParams());
    params.put("instances", List.of(spec));

    JsonRpcResponse response = call("agent.register", params, session).join();

    assertThat(rejectionMessage(response))
        .isEqualTo(
            "unknown field \"adminPassword\" (valid fields: capabilities, capacity, category, endpoint,"
                + " managementUrl, name, pgPoolSize, pgWorkerPoolSize, pool, poolEndpoint, ...)");
  }

  @Test
  void registerTypeMismatch_messageIsNeutralWithoutJacksonRawText() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    Map<String, Object> spec = instanceSpec();
    spec.put("capacity", "not-a-number");
    Map<String, Object> params = new HashMap<>(registerParams());
    params.put("instances", List.of(spec));

    JsonRpcResponse response = call("agent.register", params, session).join();

    assertThat(response.error().message()).isEqualTo("params do not match RegisterRequest");
    assertThat(rejectionMessage(response)).isEqualTo("params do not match RegisterRequest");
  }

  @Test
  void registerNullParams_messageNamesRecord() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);

    JsonRpcResponse response = call("agent.register", null, session).join();

    assertThat(rejectionMessage(response)).isEqualTo("params missing for RegisterRequest");
  }

  @Test
  void registerInvalidAgentVersion_messageCarriesFieldActualValueAndExpectedFormat()
      throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    Map<String, Object> params = new HashMap<>(registerParams());
    params.put("agentVersion", "01.2.3");

    JsonRpcResponse response = call("agent.register", params, session).join();

    assertThat(rejectionMessage(response))
        .isEqualTo(
            "invalid RegisterRequest: agentVersion must be major.minor.patch without leading"
                + " zeros, e.g. 0.11.7 (field: agentVersion, got: \"01.2.3\")");
  }

  @Test
  void registerInvalidCapacity_messageCarriesPathAndNumericValue() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    Map<String, Object> spec = instanceSpec();
    spec.put("capacity", 0);
    Map<String, Object> params = new HashMap<>(registerParams());
    params.put("instances", List.of(spec));

    JsonRpcResponse response = call("agent.register", params, session).join();

    assertThat(rejectionMessage(response))
        .isEqualTo(
            "invalid RegisterRequest: must be greater than or equal to 1 (field:"
                + " instances[0].capacity, got: 0)");
  }

  @Test
  void registerInvalidValue_isSanitizedBeforeEcho() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    Map<String, Object> params = new HashMap<>(registerParams());
    params.put("agentVersion", "01.2.3\n" + "x".repeat(300));

    JsonRpcResponse response = call("agent.register", params, session).join();

    String message = rejectionMessage(response);
    assertThat(message).doesNotContain("\n");
    assertThat(message)
        .contains("(field: agentVersion, got: \"01.2.3" + "x".repeat(194) + "...\")");
    assertThat(message).doesNotContain("x".repeat(195));
  }

  @Test
  void delayedCloseSkipsWhenAgentDisconnectedOrWasSuperseded() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession oldSession = establishedSession(AGENT_ID);
    when(agentRegistryFacade.register(any(), any()))
        .thenThrow(new ConflictException(SlotErrorCode.INSTANCE_AGENT_MISMATCH, "old rejection"));
    call("agent.register", registerParams(), oldSession).join();
    Instant now = Instant.now();

    WebSocketSession newSession = establishedSession(AGENT_ID);
    assertThat(registry.closeRejectedConnections(now.plusSeconds(6))).isZero();
    verify(oldSession, never()).close(any(CloseStatus.class));
    verify(newSession, never()).close(any(CloseStatus.class));
    assertThat(registry.closeRejectedConnections(now.plusSeconds(30))).isZero();

    connectionClosed(newSession);
    registry.principalConnected(agentPrincipal());
    WebSocketSession disconnected = establishedSession(AGENT_ID);
    doThrow(new ConflictException(SlotErrorCode.INSTANCE_AGENT_MISMATCH, "new rejection"))
        .when(agentRegistryFacade)
        .register(any(), any());
    call("agent.register", registerParams(), disconnected).join();
    connectionClosed(disconnected);
    assertThat(registry.closeRejectedConnections(now.plusSeconds(60))).isZero();
    verify(disconnected, never()).close(any(CloseStatus.class));
  }

  @Test
  void delayedCloseClosesOnlyCheckedSessionWhenSupersededBeforeClose() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession oldSession = establishedSession(AGENT_ID);
    when(agentRegistryFacade.register(any(), any()))
        .thenThrow(new ConflictException(SlotErrorCode.INSTANCE_AGENT_MISMATCH, "rejected"));
    call("agent.register", registerParams(), oldSession).join();
    AgentConnectionRegistry raced = spy(registry);
    AtomicReference<WebSocketSession> replacement = new AtomicReference<>();
    doAnswer(
            invocation -> {
              replacement.set(establishedSession(AGENT_ID));
              invocation.callRealMethod();
              return null;
            })
        .when(raced)
        .closeRejectedSession(any(WebSocketSession.class));

    assertThat(raced.closeRejectedConnections(Instant.now().plusSeconds(6))).isEqualTo(1);

    ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
    verify(oldSession).close(status.capture());
    assertThat(status.getValue().getCode()).isEqualTo(1008);
    assertThat(status.getValue().getReason()).isEqualTo("register rejected");
    verify(raced, never()).disconnect(anyString(), anyString());
    verify(replacement.get(), never()).close(any(CloseStatus.class));
  }

  @Test
  void callFromStaleSessionIsDropped() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession oldSession = establishedSession(AGENT_ID);
    WebSocketSession newSession = establishedSession(AGENT_ID);

    CompletableFuture<JsonRpcResponse> response =
        call("agent.register", registerParams(), oldSession);

    assertThat(response).isNull();
    verifyNoInteractions(agentRegistryFacade);
    verify(newSession, never()).close(any(CloseStatus.class));
  }

  @Test
  void unknownMethodGetsMethodNotFound() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);

    JsonRpcResponse response = call("agent.ping", Map.of(), session).join();

    assertThat(response.error().code()).isEqualTo(-32601);
    verifyNoInteractions(agentRegistryFacade);
  }

  @Test
  void registerNotifyIsNoLongerHandled() throws Exception {
    registry.principalConnected(agentPrincipal());
    establishedSession(AGENT_ID);

    notify("agent.register", registerParams());

    verifyNoInteractions(agentRegistryFacade);
  }

  @Test
  void heartbeatBusinessRejection_doesNotDisconnect() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    when(agentRegistryFacade.isAgentIdentityValid(any())).thenReturn(true);
    doThrow(new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "unknown instance"))
        .when(agentRegistryFacade)
        .heartbeat(any(), any());

    notify("agent.heartbeat", heartbeatParams());

    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void notifyAfterHandshakeFailureCleanup_dropped() throws Exception {
    registry.principalConnected(agentPrincipal());
    registry.principalHandshakeFailed(AGENT_ID);

    notify("agent.register", registerParams());

    verifyNoInteractions(agentRegistryFacade);
  }

  @Test
  void notifyWithoutPrincipal_dropped() throws Exception {
    establishedSession(AGENT_ID);

    notify("agent.register", registerParams());

    verifyNoInteractions(agentRegistryFacade);
  }

  @Test
  void lateResultHook_forwardsToReconcileFacade() {
    JsonRpcResponse response = JsonRpcResponse.success(7, "ok");

    lateResultSlot.get().onLateResult(AGENT_ID, "op-1", response);

    verify(agentReconcileFacade).onLateResult(AGENT_ID, "op-1", response);
  }

  @Test
  void disconnectCallback_flipsAgentDown() {
    disconnectSlot.get().accept(AGENT_ID, CloseStatus.GOING_AWAY);

    verify(agentMetricsFacade).onAgentDisconnected(AGENT_ID);
    verify(agentRegistryFacade).applyAgentDown(AGENT_ID, "ws closed: " + CloseStatus.GOING_AWAY);
  }

  @Test
  void disconnectCallback_facadeFailure_doesNotPropagate() {
    doThrow(new IllegalStateException("meta db down"))
        .when(agentRegistryFacade)
        .applyAgentDown(anyString(), anyString());

    org.assertj.core.api.Assertions.assertThatCode(
            () -> disconnectSlot.get().accept(AGENT_ID, CloseStatus.NORMAL))
        .doesNotThrowAnyException();
  }

  @Test
  void disconnectCallback_metricsFacadeFailure_stillFlipsAgentDown() {
    doThrow(new IllegalStateException("metrics blew up"))
        .when(agentMetricsFacade)
        .onAgentDisconnected(AGENT_ID);

    disconnectSlot.get().accept(AGENT_ID, CloseStatus.NORMAL);

    verify(agentRegistryFacade).applyAgentDown(AGENT_ID, "ws closed: " + CloseStatus.NORMAL);
  }

  @Test
  void agentResults_decodedAndApplied() throws Exception {
    registry.principalConnected(agentPrincipal());
    establishedSession(AGENT_ID);

    notify(
        "agent.results",
        List.of(
            Map.of(
                "operationId", "op-9",
                "state", "completed",
                "outcome", "SUCCESS",
                "result", "")));

    ArgumentCaptor<List<AgentMessages.OpReport>> reports = ArgumentCaptor.captor();
    verify(agentReconcileFacade).applyAgentResults(eq(AGENT_ID), reports.capture());
    assertThat(reports.getValue()).hasSize(1);
    assertThat(reports.getValue().get(0).operationId()).isEqualTo("op-9");
    assertThat(reports.getValue().get(0).state()).isEqualTo("completed");
  }

  @Test
  void agentResults_nullParams_warnsAndKeepsConnection() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);

    notify("agent.results", null);

    verify(agentReconcileFacade, never()).applyAgentResults(anyString(), any());
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void agentResults_malformedShape_warnsAndKeepsConnection() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);

    notify("agent.results", Map.of("operationId", "op-9"));

    verify(agentReconcileFacade, never()).applyAgentResults(anyString(), any());
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void unknownNotifyMethod_ignored() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);

    notify("agent.nonsense", Map.of("k", "v"));

    verifyNoInteractions(agentRegistryFacade, agentReconcileFacade);
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void heartbeatNullParams_businessRejection_keepsConnection() throws Exception {
    registry.principalConnected(agentPrincipal());
    WebSocketSession session = establishedSession(AGENT_ID);
    when(agentRegistryFacade.isAgentIdentityValid(any())).thenReturn(true);

    notify("agent.heartbeat", null);

    verify(agentRegistryFacade, never()).heartbeat(any(), any());
    verify(session, never()).close(any(CloseStatus.class));
  }

  @Test
  void disconnect_closeFailure_doesNotPropagate() throws Exception {
    WebSocketSession session = establishedSession(AGENT_ID);
    doThrow(new java.io.IOException("container gone")).when(session).close(any(CloseStatus.class));

    org.assertj.core.api.Assertions.assertThatCode(() -> registry.disconnect(AGENT_ID, "r"))
        .doesNotThrowAnyException();
  }
}
