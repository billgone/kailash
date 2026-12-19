/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.websocket;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.ijsonrpc.JsonRpcServerHandler;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import com.wxcount.kailash.engine.agent.facade.AgentReconcileFacade;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
public class AgentConnectionRegistry {

  static final String NOTIFY_REGISTER = "agent.register";

  static final String NOTIFY_HEARTBEAT = "agent.heartbeat";

  static final String NOTIFY_AGENT_RESULTS = "agent.results";

  private static final int CLOSE_REASON_MAX = 120;

  private final JsonRpcServer jsonRpcServer;
  private final AgentRegistryFacade agentRegistryFacade;
  private final AgentReconcileFacade agentReconcileFacade;
  private final AgentMetricsFacade agentMetricsFacade;
  private final ObjectMapper objectMapper;
  private final Validator validator;
  private final Map<String, AgentConnection> connections = new ConcurrentHashMap<>();

  private record AgentConnection(AuthContext.CurrentUser principal, WebSocketSession session) {}

  public AgentConnectionRegistry(
      JsonRpcServer jsonRpcServer,
      AgentRegistryFacade agentRegistryFacade,
      AgentReconcileFacade agentReconcileFacade,
      AgentMetricsFacade agentMetricsFacade,
      ObjectMapper objectMapper,
      Validator validator) {
    this.jsonRpcServer = jsonRpcServer;
    this.agentRegistryFacade = agentRegistryFacade;
    this.agentReconcileFacade = agentReconcileFacade;
    this.agentMetricsFacade = agentMetricsFacade;
    this.objectMapper = objectMapper;
    this.validator = validator;
    jsonRpcServer.onNotify(this::routeNotify);
    jsonRpcServer.onDisconnect(this::handleDisconnect);
    jsonRpcServer.setLateResultHandler(this::routeLateResult);
  }

  public WebSocketHandler observingHandler() {
    return new SessionObservingHandler(jsonRpcServer.handler());
  }

  void principalConnected(AuthContext.CurrentUser current) {
    AgentConnection existing = connections.get(current.username());
    connections.put(
        current.username(),
        new AgentConnection(current, existing == null ? null : existing.session()));
  }

  void principalHandshakeFailed(String agentId) {
    AgentConnection conn = connections.get(agentId);
    if (conn != null && conn.session() == null) {
      connections.remove(agentId, conn);
    }
  }

  public boolean isConnected(String agentId) {
    return liveSession(agentId) != null;
  }

  public Set<String> connectedAgentIds() {
    return connections.entrySet().stream()
        .filter(entry -> entry.getValue().session() != null && entry.getValue().session().isOpen())
        .map(Map.Entry::getKey)
        .collect(Collectors.toUnmodifiableSet());
  }

  @SuppressWarnings("PMD.CloseResource")
  public void disconnect(String agentId, String reason) {
    WebSocketSession session = liveSession(agentId);
    if (session == null) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[agent-ws] disconnect requested but no live connection, agentId={}, reason={}",
            agentId,
            reason);
      }
      return;
    }
    String trimmed = reason == null ? "" : reason;
    if (trimmed.length() > CLOSE_REASON_MAX) {
      trimmed = trimmed.substring(0, CLOSE_REASON_MAX);
    }
    log.info("[agent-ws] disconnecting agent, agentId={}, reason={}", agentId, reason);
    try {
      session.close(CloseStatus.POLICY_VIOLATION.withReason(trimmed));
    } catch (Exception e) {
      log.warn(
          "[agent-ws] disconnect close failed, relying on container callbacks, agentId={},"
              + " reason={}",
          agentId,
          reason,
          e);
    }
  }

  private WebSocketSession liveSession(String agentId) {
    AgentConnection conn = connections.get(agentId);
    return conn != null && conn.session() != null && conn.session().isOpen()
        ? conn.session()
        : null;
  }

  private void routeNotify(String connectionKey, JsonRpcRequest request) {
    AgentConnection conn = connections.get(connectionKey);
    if (conn == null || conn.principal() == null) {
      log.error(
          "[agent-ws] notify from unregistered connection dropped, key={}, method={}",
          connectionKey,
          request.method());
      return;
    }
    AuthContext.CurrentUser principal = conn.principal();
    try {
      switch (request.method() == null ? "" : request.method()) {
        case NOTIFY_REGISTER -> {
          agentRegistryFacade.register(
              principal, decode(request.params(), AgentMessages.RegisterRequest.class));

          agentMetricsFacade.onAgentRegistered(connectionKey);

          agentReconcileFacade.reconcileOnReconnect(connectionKey);
        }
        case NOTIFY_HEARTBEAT -> {

          if (agentRegistryFacade.isAgentIdentityValid(principal)) {
            agentRegistryFacade.heartbeat(
                principal, decode(request.params(), AgentMessages.HeartbeatRequest.class));
          } else {
            log.warn(
                "[agent-ws] agent identity no longer valid, disconnecting, agentId={}",
                connectionKey);
            disconnect(connectionKey, "identity no longer valid (account deleted or role changed)");
          }
        }
        case NOTIFY_AGENT_RESULTS ->

            agentReconcileFacade.applyAgentResults(
                connectionKey, decodeOpReports(request.params()));
        default ->
            log.warn(
                "[agent-ws] unknown notify ignored, key={}, method={}",
                connectionKey,
                request.method());
      }
    } catch (BaseException e) {
      log.warn(
          "[agent-ws] notify rejected, key={}, method={}, errorCode={}, detail={}",
          connectionKey,
          request.method(),
          e.getErrorCode().messageKey(),
          e.getMessage());
      if (NOTIFY_REGISTER.equals(request.method())) {

        disconnect(connectionKey, "register rejected: " + e.getMessage());
      }
    } catch (Exception e) {
      log.error(
          "[agent-ws] notify handling failed, key={}, method={}",
          connectionKey,
          request.method(),
          e);
    }
  }

  private void routeLateResult(String connectionKey, String correlation, JsonRpcResponse response) {
    agentReconcileFacade.onLateResult(connectionKey, correlation, response);
  }

  private void handleDisconnect(String connectionKey, CloseStatus status) {
    log.info("[agent-ws] agent disconnected, agentId={}, closeStatus={}", connectionKey, status);

    try {
      agentMetricsFacade.onAgentDisconnected(connectionKey);
    } catch (Exception e) {
      log.error(
          "[agent-ws] agent metrics disconnect hook failed, agentId={}, closeStatus={}",
          connectionKey,
          status,
          e);
    }
    try {
      agentRegistryFacade.applyAgentDown(connectionKey, "ws closed: " + status);
    } catch (Exception e) {
      log.error(
          "[agent-ws] agent DOWN flip failed, agentId={}, closeStatus={}",
          connectionKey,
          status,
          e);
    }
  }

  private final class SessionObservingHandler extends WebSocketHandlerDecorator {

    SessionObservingHandler(WebSocketHandler delegate) {
      super(delegate);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
      super.afterConnectionEstablished(session);
      String key = connectionKeyOf(session);
      if (key == null) {
        return;
      }
      connections.compute(
          key,
          (agentId, conn) ->
              conn == null
                  ? new AgentConnection(null, session)
                  : new AgentConnection(conn.principal(), session));
      if (log.isDebugEnabled()) {
        log.debug("[agent-ws] session established, agentId={}, sessionId={}", key, session.getId());
      }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus)
        throws Exception {
      sessionGone(session);
      super.afterConnectionClosed(session, closeStatus);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception)
        throws Exception {
      sessionGone(session);
      super.handleTransportError(session, exception);
    }

    private void sessionGone(WebSocketSession session) {
      String key = connectionKeyOf(session);
      if (key == null) {
        return;
      }
      AgentConnection conn = connections.get(key);
      if (conn != null && session.equals(conn.session())) {
        connections.remove(key, conn);
        if (log.isDebugEnabled()) {
          log.debug("[agent-ws] session gone, agentId={}, sessionId={}", key, session.getId());
        }
      }
    }

    private String connectionKeyOf(WebSocketSession session) {
      Object key = session.getAttributes().get(JsonRpcServerHandler.ATTR_CONNECTION_KEY);
      return key instanceof String connectionKey && !connectionKey.isBlank() ? connectionKey : null;
    }
  }

  private <T> T decode(Object params, Class<T> type) {
    if (params == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "notify params missing for " + type.getSimpleName());
    }
    T decoded;
    try {
      decoded = objectMapper.convertValue(params, type);
    } catch (JacksonException e) {

      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "notify params do not match " + type.getSimpleName() + ": " + e.getMessage(),
          e);
    }
    Set<ConstraintViolation<T>> violations = validator.validate(decoded);
    if (!violations.isEmpty()) {
      String detail =
          violations.stream()
              .map(violation -> violation.getPropertyPath() + " " + violation.getMessage())
              .sorted()
              .collect(Collectors.joining("; "));
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "invalid " + type.getSimpleName() + ": " + detail);
    }
    return decoded;
  }

  private List<AgentMessages.OpReport> decodeOpReports(Object params) {
    if (params == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "notify params missing for agent.results");
    }
    try {
      return objectMapper.convertValue(params, new TypeReference<>() {});
    } catch (JacksonException e) {

      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "notify params do not match OpReport array: " + e.getMessage(),
          e);
    }
  }
}
