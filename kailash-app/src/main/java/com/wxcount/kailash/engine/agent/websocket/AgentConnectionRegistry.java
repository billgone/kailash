/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.websocket;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.ijsonrpc.JsonRpcServerHandler;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest;
import com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterResponse;
import com.wxcount.kailash.app.web.UnknownFieldMessages;
import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import com.wxcount.kailash.engine.agent.facade.AgentReconcileFacade;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.engine.slot.facade.CredentialGroupFacade;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.PropertyBindingException;

@Slf4j
@Component

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentConnectionRegistry {

  static final String METHOD_REGISTER = "agent.register";

  static final Duration REJECTED_CLOSE_DELAY = Duration.ofSeconds(5);

  static final String NOTIFY_HEARTBEAT = "agent.heartbeat";

  static final String METHOD_CREDENTIAL_GROUP_JOIN = "credentialGroup.join";

  static final String METHOD_CREDENTIAL_GROUP_CONFIRM = "credentialGroup.confirm";

  static final String METHOD_CREDENTIAL_GROUP_LEAVE = "credentialGroup.leave";

  private static final String CREDENTIAL_GROUP_INTERNAL_ERROR_MESSAGE = "凭证组回调处理失败，请稍后重试";

  static final String NOTIFY_AGENT_RESULTS = "agent.results";

  private static final int CLOSE_REASON_MAX = 120;

  private final JsonRpcServer jsonRpcServer;
  private final AgentRegistryFacade agentRegistryFacade;
  private final AgentReconcileFacade agentReconcileFacade;
  private final AgentMetricsFacade agentMetricsFacade;
  private final CredentialGroupFacade credentialGroupFacade;
  private final ExecutorService credentialGroupCallExecutor;
  private final ObjectMapper objectMapper;
  private final Validator validator;
  private final Map<String, AgentConnection> connections = new ConcurrentHashMap<>();
  private final Queue<RejectedClose> rejectedCloses = new ConcurrentLinkedQueue<>();

  private record AgentConnection(
      AuthContext.CurrentUser principal, WebSocketSession session, JsonRpcDispatcher dispatcher) {}

  private record RejectedClose(String agentId, WebSocketSession session, Instant deadline) {}

  public AgentConnectionRegistry(
      JsonRpcServer jsonRpcServer,
      AgentRegistryFacade agentRegistryFacade,
      AgentReconcileFacade agentReconcileFacade,
      AgentMetricsFacade agentMetricsFacade,
      CredentialGroupFacade credentialGroupFacade,
      @Qualifier("credentialGroupCallExecutor") ExecutorService credentialGroupCallExecutor,
      ObjectMapper objectMapper,
      Validator validator) {
    this.jsonRpcServer = jsonRpcServer;
    this.agentRegistryFacade = agentRegistryFacade;
    this.agentReconcileFacade = agentReconcileFacade;
    this.agentMetricsFacade = agentMetricsFacade;
    this.credentialGroupFacade = credentialGroupFacade;
    this.credentialGroupCallExecutor = credentialGroupCallExecutor;
    this.objectMapper = objectMapper;
    this.validator = validator;
    jsonRpcServer.onCall(this::routeCall);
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
        new AgentConnection(
            current, existing == null ? null : existing.session(), newRegisterDispatcher(current)));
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

  private JsonRpcDispatcher newRegisterDispatcher(AuthContext.CurrentUser principal) {
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    dispatcher.register(
        METHOD_REGISTER,
        request -> {
          long startedNanos = System.nanoTime();
          try {
            RegisterRequest req = decode(request.params(), AgentMessages.RegisterRequest.class);
            log.info(
                "[agent-ws] register received, agentId={}, agentVersion={}, instanceCount={}",
                principal.username(),
                req.agentVersion(),
                req.instances().size());
            RegisterResponse response = agentRegistryFacade.register(principal, req);
            if (!isConnectionServing(principal.username())) {

              log.warn(
                  "[agent-ws] register committed after disconnect, agentId={}, elapsedMs={}",
                  principal.username(),
                  elapsedMillis(startedNanos));

              try {
                agentRegistryFacade.applyAgentDownIfStillDisconnected(
                    principal.username(),
                    "register committed after disconnect",
                    () -> !isConnectionServing(principal.username()));
              } catch (Exception e) {
                log.error(
                    "[agent-ws] register committed after disconnect, DOWN flip failed, agentId={}",
                    principal.username(),
                    e);
              }
              return response;
            }

            try {
              agentMetricsFacade.onAgentRegistered(principal.username());
            } catch (Exception e) {
              log.error(
                  "[agent-ws] agent metrics register hook failed, agentId={}",
                  principal.username(),
                  e);
            }
            try {
              agentReconcileFacade.reconcileOnReconnect(principal.username());
            } catch (Exception e) {
              log.error(
                  "[agent-ws] reconnect reconcile failed, agentId={}", principal.username(), e);
            }
            log.info(
                "[agent-ws] register succeeded, agentId={}, elapsedMs={}, engineVersion={},"
                    + " heartbeatIntervalSeconds={}",
                principal.username(),
                elapsedMillis(startedNanos),
                response.engineVersion(),
                response.heartbeatIntervalSeconds());
            return response;
          } catch (BaseException e) {
            log.warn(
                "[agent-ws] register rejected, agentId={}, elapsedMs={}, httpStatus={}, messageKey={},"
                    + " detail={}",
                principal.username(),
                elapsedMillis(startedNanos),
                e.getHttpStatus(),
                e.getErrorCode().messageKey(),
                e.getMessage());
            return JsonRpcResponse.failure(
                request.id(),
                JsonRpcError.applicationError(
                    e.getMessage(),
                    Map.of(
                        "httpStatus", e.getHttpStatus(),
                        "messageKey", e.getErrorCode().messageKey(),
                        "message", e.getMessage())));
          }
        });
    registerCredentialGroupHandlers(dispatcher, principal);
    return dispatcher;
  }

  private void registerCredentialGroupHandlers(
      JsonRpcDispatcher dispatcher, AuthContext.CurrentUser principal) {
    dispatcher.register(
        METHOD_CREDENTIAL_GROUP_JOIN,
        request -> {
          try {
            JoinParams params = decode(request.params(), JoinParams.class);
            return submitCredentialGroupCall(
                request,
                () ->
                    JsonRpcResponse.success(
                        request.id(),
                        credentialGroupFacade.join(
                            principal,
                            params.credentialGroupId(),
                            params.slotId(),
                            params.requestedPassword())));
          } catch (BaseException e) {
            return credentialGroupFailure(request, e);
          }
        });
    dispatcher.register(
        METHOD_CREDENTIAL_GROUP_CONFIRM,
        request -> {
          try {
            ConfirmParams params = decode(request.params(), ConfirmParams.class);
            return submitCredentialGroupCall(
                request,
                () -> {
                  credentialGroupFacade.confirm(
                      principal,
                      params.credentialGroupId(),
                      params.slotId(),
                      params.actualPassword(),
                      params.groupHex());
                  return JsonRpcResponse.success(request.id(), null);
                });
          } catch (BaseException e) {
            return credentialGroupFailure(request, e);
          }
        });
    dispatcher.register(
        METHOD_CREDENTIAL_GROUP_LEAVE,
        request -> {
          try {
            LeaveParams params = decode(request.params(), LeaveParams.class);
            return submitCredentialGroupCall(
                request,
                () ->
                    JsonRpcResponse.success(
                        request.id(),
                        credentialGroupFacade.leave(
                            principal,
                            params.credentialGroupId(),
                            params.slotId(),
                            params.accountCreated())));
          } catch (BaseException e) {
            return credentialGroupFailure(request, e);
          }
        });
  }

  private CompletableFuture<JsonRpcResponse> submitCredentialGroupCall(
      JsonRpcRequest request, Supplier<JsonRpcResponse> operation) {
    try {
      return CompletableFuture.supplyAsync(
          () -> {
            try {
              return operation.get();
            } catch (BaseException e) {
              return credentialGroupFailure(request, e);
            } catch (RuntimeException e) {
              return credentialGroupInternalFailure(request, e);
            }
          },
          credentialGroupCallExecutor);
    } catch (RejectedExecutionException e) {
      log.warn(
          "[credential-group-rpc] callback executor rejected task, method={}, id={}",
          request.method(),
          request.id(),
          e);
      String message = "凭证组回调执行器已拒绝任务，请稍后重试";
      return CompletableFuture.completedFuture(
          JsonRpcResponse.failure(
              request.id(),
              JsonRpcError.applicationError(
                  message,
                  Map.of(
                      "httpStatus",
                      503,
                      "messageKey",
                      KailashErrorCode.SERVICE_UNAVAILABLE.messageKey(),
                      "message",
                      message))));
    }
  }

  private JsonRpcResponse credentialGroupInternalFailure(
      JsonRpcRequest request, RuntimeException e) {
    log.error(
        "[credential-group-rpc] callback failed unexpectedly, method={}, id={}",
        request.method(),
        request.id(),
        e);
    return JsonRpcResponse.failure(
        request.id(),
        JsonRpcError.applicationError(
            CREDENTIAL_GROUP_INTERNAL_ERROR_MESSAGE,
            Map.of(
                "httpStatus",
                500,
                "messageKey",
                KailashErrorCode.INTERNAL_ERROR.messageKey(),
                "message",
                CREDENTIAL_GROUP_INTERNAL_ERROR_MESSAGE)));
  }

  private JsonRpcResponse credentialGroupFailure(JsonRpcRequest request, BaseException e) {
    log.warn(
        "[credential-group-rpc] callback rejected, method={}, id={}, httpStatus={}, messageKey={},"
            + " detail={}",
        request.method(),
        request.id(),
        e.getHttpStatus(),
        e.getErrorCode().messageKey(),
        e.getMessage());
    return JsonRpcResponse.failure(
        request.id(),
        JsonRpcError.applicationError(
            e.getMessage(),
            Map.of(
                "httpStatus", e.getHttpStatus(),
                "messageKey", e.getErrorCode().messageKey(),
                "message", e.getMessage())));
  }

  private record JoinParams(
      @NotNull Long credentialGroupId,
      @NotBlank String slotId,
      @NotBlank String requestedPassword) {}

  private record ConfirmParams(
      @NotNull Long credentialGroupId,
      @NotBlank String slotId,
      @NotBlank String actualPassword,
      String groupHex) {}

  private record LeaveParams(
      @NotNull Long credentialGroupId, @NotBlank String slotId, @NotNull Boolean accountCreated) {}

  private static long elapsedMillis(long startedNanos) {
    return (System.nanoTime() - startedNanos) / 1_000_000;
  }

  private boolean isConnectionServing(String agentId) {
    return liveSession(agentId) != null;
  }

  @SuppressWarnings("PMD.CloseResource")
  private CompletableFuture<JsonRpcResponse> routeCall(
      String connectionKey, WebSocketSession session, JsonRpcRequest request) {
    AgentConnection conn = connections.get(connectionKey);
    if (conn == null
        || conn.principal() == null
        || conn.dispatcher() == null
        || !session.equals(conn.session())) {
      log.warn(
          "[agent-ws] stale RPC call dropped, key={}, method={}, id={}",
          connectionKey,
          request.method(),
          request.id());
      return null;
    }
    return conn.dispatcher()
        .dispatchAsync(request)
        .thenApply(
            response -> {
              if (METHOD_REGISTER.equals(request.method())) {
                if (isBusinessRejection(response)) {
                  rejectedCloses.add(
                      new RejectedClose(
                          connectionKey, session, Instant.now().plus(REJECTED_CLOSE_DELAY)));
                } else if (response.error() == null) {

                  rejectedCloses.removeIf(entry -> session.equals(entry.session()));
                }
              }
              return response;
            });
  }

  private static boolean isBusinessRejection(JsonRpcResponse response) {
    if (response.error() == null || !(response.error().data() instanceof Map<?, ?> data)) {
      return false;
    }
    return data.get("httpStatus") instanceof Number status
        && status.intValue() >= 400
        && status.intValue() <= 499;
  }

  public int closeRejectedConnections(Instant now) {
    int closed = 0;
    for (Iterator<RejectedClose> it = rejectedCloses.iterator(); it.hasNext(); ) {
      RejectedClose entry = it.next();
      if (!entry.session().equals(liveSession(entry.agentId()))) {
        it.remove();
        continue;
      }
      if (!now.isBefore(entry.deadline())) {
        closeRejectedSession(entry.session());
        it.remove();
        closed++;
      }
    }
    return closed;
  }

  @SuppressWarnings("PMD.CloseResource")
  void closeRejectedSession(WebSocketSession session) {
    String agentId = (String) session.getAttributes().get(JsonRpcServerHandler.ATTR_CONNECTION_KEY);
    log.info(
        "[agent-ws] closing rejected session, agentId={}, sessionId={}", agentId, session.getId());
    try {
      session.close(CloseStatus.POLICY_VIOLATION.withReason("register rejected"));
    } catch (Exception e) {
      log.warn(
          "[agent-ws] rejected session close failed, agentId={}, sessionId={}",
          agentId,
          session.getId(),
          e);
    }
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
          "[agent-ws] notify rejected, key={}, method={}, httpStatus={}, messageKey={}, detail={}",
          connectionKey,
          request.method(),
          e.getHttpStatus(),
          e.getErrorCode().messageKey(),
          e.getMessage());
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
                  ? new AgentConnection(null, session, null)
                  : new AgentConnection(conn.principal(), session, conn.dispatcher()));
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
          KailashErrorCode.INVALID_ARGUMENT, "params missing for " + type.getSimpleName());
    }
    T decoded;
    try {
      decoded = objectMapper.convertValue(params, type);
    } catch (JacksonException e) {

      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, conversionFailure(type.getSimpleName(), e), e);
    }
    Set<ConstraintViolation<T>> violations = validator.validate(decoded);
    if (!violations.isEmpty()) {
      String detail =
          violations.stream()
              .map(AgentConnectionRegistry::violationDetail)
              .sorted()
              .collect(Collectors.joining("; "));
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "invalid " + type.getSimpleName() + ": " + detail);
    }
    return decoded;
  }

  private static String violationDetail(ConstraintViolation<?> violation) {
    Object invalidValue = violation.getInvalidValue();
    String actual = UnknownFieldMessages.sanitizeValue(invalidValue);
    if (invalidValue instanceof CharSequence) {
      actual = "\"" + actual + "\"";
    }
    return violation.getMessage()
        + " (field: "
        + violation.getPropertyPath()
        + ", got: "
        + actual
        + ")";
  }

  private static String conversionFailure(String subject, JacksonException e) {
    if (e instanceof PropertyBindingException pbe && pbe.getPropertyName() != null) {
      return UnknownFieldMessages.unknownField(
          pbe.getPropertyName(), pbe.getKnownPropertyIds(), UnknownFieldMessages.categoryOf(pbe));
    }
    return "params do not match " + subject;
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
          KailashErrorCode.INVALID_ARGUMENT, conversionFailure("OpReport array", e), e);
    }
  }
}
