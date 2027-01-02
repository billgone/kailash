/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadGatewayException;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.GatewayTimeoutException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.RateLimitException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.common.exception.UnprocessableEntityException;
import com.wxcount.common.misc.NanoIdGenerator;
import com.wxcount.ijsonrpc.IjsonrpcErrorCode;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.kernel.AgentMetricsSnapshotter;
import com.wxcount.kailash.agentcore.kernel.AgentSnapshotReconciler;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.pool.service.PoolLateResultHandler;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.engine.slot.service.AcquireRecoveryException;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
@Slf4j
@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentOperationService {

  private static final List<OperationStatus> UNRESOLVED_STATES =
      List.of(OperationStatus.SENT, OperationStatus.DISCONNECTED);

  private static final String RESULT_FAILED_REASON = "AGENT_RESULT_FAILED";

  private static final String DISPATCH_TIMEOUT_REASON = "AGENT_DISPATCH_TIMEOUT";

  private static final String DISPATCH_MESSAGE_TOO_LARGE_REASON =
      "AGENT_DISPATCH_MESSAGE_TOO_LARGE";

  private static final String DISPATCH_RESPONSE_TOO_LARGE_REASON =
      "AGENT_DISPATCH_RESPONSE_TOO_LARGE";

  private static final String DISCONNECTED_TIMEOUT_REASON = "AGENT_DISCONNECTED_TIMEOUT";

  static final String METHOD_RECONCILE_OPS = "agent.reconcileOps";

  static final String METHOD_RECONCILE_SNAPSHOTS = "agent.reconcileSnapshots";

  private static final long GET_MARGIN_MILLIS = 1_000;

  private static final Duration STUCK_ALERT_THRESHOLD = Duration.ofHours(1);

  private static final int COMPENSATION_LOCK_STRIPES = 256;

  private static final List<ErrorCode[]> REMOTE_ERROR_CODE_REGISTRIES =
      List.of(
          AgentErrorCode.values(),
          AuthErrorCode.values(),
          KailashErrorCode.values(),
          SlotErrorCode.values(),
          SystemErrorCode.values());

  private record Finalization(boolean applied, String result) {}

  private record DispatchedOperation(
      OperationEntity sent, CompletableFuture<JsonRpcResponse> invocation) {}

  private final OperationRepository repository;
  private final SlotRepository slotRepository;
  private final SnapshotRepository snapshotRepository;
  private final AgentOperationProperties properties;
  private final PoolProperties poolProperties;
  private final EmbeddedAgentProperties embeddedProperties;
  private final ObjectMapper objectMapper;
  private final AuditService auditService;
  private final AuditEventRepository auditEventRepository;
  private final JsonRpcServer jsonRpcServer;
  private final KailashMetrics metrics;
  private final ReentrantLock[] compensationLocks = new ReentrantLock[COMPENSATION_LOCK_STRIPES];

  private final ObjectProvider<AgentSnapshotReconciler> embeddedSnapshotReconciler;

  private final ObjectProvider<AgentStripeExecutor> embeddedStripes;

  private final ObjectProvider<PoolLateResultHandler> poolFacade;

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public AgentOperationService(
      OperationRepository repository,
      SlotRepository slotRepository,
      SnapshotRepository snapshotRepository,
      AgentOperationProperties properties,
      PoolProperties poolProperties,
      EmbeddedAgentProperties embeddedProperties,
      ObjectMapper objectMapper,
      AuditService auditService,
      AuditEventRepository auditEventRepository,
      JsonRpcServer jsonRpcServer,
      KailashMetrics metrics,
      ObjectProvider<AgentSnapshotReconciler> embeddedSnapshotReconciler,
      ObjectProvider<AgentStripeExecutor> embeddedStripes,
      ObjectProvider<PoolLateResultHandler> poolFacade) {
    for (int i = 0; i < compensationLocks.length; i++) {
      compensationLocks[i] = new ReentrantLock();
    }
    this.repository = repository;
    this.slotRepository = slotRepository;
    this.snapshotRepository = snapshotRepository;
    this.properties = properties;
    this.poolProperties = poolProperties;
    this.embeddedProperties = embeddedProperties;
    this.objectMapper = objectMapper;
    this.auditService = auditService;
    this.auditEventRepository = auditEventRepository;
    this.jsonRpcServer = jsonRpcServer;
    this.metrics = metrics;
    this.embeddedSnapshotReconciler = embeddedSnapshotReconciler;
    this.embeddedStripes = embeddedStripes;
    this.poolFacade = poolFacade;
  }

  public String executeAndAwait(
      String op, String slotId, String agentId, String instanceName, String payloadJson) {
    OperationType operationType = parseOperationType(op);
    if (operationType == OperationType.DEPROVISION) {
      ReentrantLock lock = compensationLock(slotId);
      lock.lock();
      try {
        return executeAndAwait(operationType, slotId, agentId, instanceName, payloadJson);
      } finally {
        lock.unlock();
      }
    }
    return executeAndAwait(operationType, slotId, agentId, instanceName, payloadJson);
  }

  private String executeAndAwait(
      OperationType operationType,
      String slotId,
      String agentId,
      String instanceName,
      String payloadJson) {
    Duration timeout =
        resolveOperationTimeout(
            operationType,
            operationType == OperationType.ACQUIRE && hasSnapshotRef(payloadJson),
            payloadJson);
    String poolAction = poolActionOf(payloadJson);
    DispatchedOperation dispatched =
        timeAgentOperation(
            operationType,
            "dispatch",
            poolAction,
            () -> {

              OperationEntity sent =
                  repository.save(
                      newOperation(operationType, slotId, agentId, instanceName, payloadJson));
              String operationId = sent.getId();
              log.info(
                  "[agent-operation] dispatch, operationId={}, op={}, slotId={}, agentId={},"
                      + " instanceName={}, requestId={}, poolAction={}",
                  operationId,
                  operationType,
                  slotId,
                  agentId,
                  instanceName,
                  logContextValue(payloadJson, "requestId"),
                  poolAction);
              CompletableFuture<JsonRpcResponse> invocation =
                  jsonRpcServer.invoke(
                      agentId,
                      rpcMethod(operationType),
                      rpcParams(operationId, slotId, instanceName, payloadJson),
                      timeout,
                      operationId);
              return new DispatchedOperation(sent, invocation);
            });
    return timeAgentOperation(
        operationType, "result", poolAction, () -> awaitResult(dispatched, timeout));
  }

  private String awaitResult(DispatchedOperation dispatched, Duration timeout) {
    OperationEntity sent = dispatched.sent();
    String operationId = sent.getId();
    OperationType operationType = sent.getOp();
    String agentId = sent.getAgentId();
    try {
      JsonRpcResponse response =
          dispatched
              .invocation()
              .get(timeout.toMillis() + GET_MARGIN_MILLIS, TimeUnit.MILLISECONDS);

      boolean succeeded = response.error() == null;
      return finalizeFromResponse(
              sent, timeout, succeeded, responseResultJson(response, sent.getOp()))
          .result();
    } catch (ExecutionException exception) {
      throw invokeFailed(operationId, agentId, operationType, timeout, exception);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      markCancelled(operationId, operationType);
      throw timeoutException(operationId, operationType, timeout, exception);
    } catch (TimeoutException exception) {
      markCancelled(operationId, operationType);
      throw timeoutException(operationId, operationType, timeout, exception);
    }
  }

  private <T> T timeAgentOperation(
      OperationType operationType, String phase, String poolAction, Supplier<T> action) {
    long startNanos = System.nanoTime();
    String outcome = "failure";
    try {
      T result = action.get();
      outcome = "success";
      return result;
    } catch (ServiceUnavailableException exception) {
      if (exception.getErrorCode() == AgentErrorCode.AGENT_OPERATION_TIMEOUT) {
        outcome = "timeout";
      }
      throw exception;
    } finally {
      metrics.recordAgentOperation(
          operationType.name(),
          phase,
          outcome,
          TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos),
          poolAction);
    }
  }

  public void recordLateResult(String agentId, String operationId, JsonRpcResponse response) {

    OperationEntity operation = repository.findById(operationId).orElse(null);
    OperationType op = operation == null ? null : operation.getOp();
    recordLateResult(
        agentId, operationId, response.error() == null, responseResultJson(response, op));
  }

  public void reconcileWithAgent(String agentId) {
    List<OperationEntity> unresolved =
        repository.findByAgentIdAndStatusIn(agentId, UNRESOLVED_STATES);
    if (unresolved.isEmpty()) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[agent-operation] reconnect reconcile skipped, no unresolved rows, agentId={}",
            agentId);
      }
      return;
    }
    List<String> operationIds = unresolved.stream().map(OperationEntity::getId).toList();
    log.info(
        "[agent-operation] reconnect reconcile started, agentId={}, unresolved={}",
        agentId,
        operationIds);
    JsonRpcResponse response;
    try {
      response =
          jsonRpcServer
              .invoke(agentId, METHOD_RECONCILE_OPS, operationIds, properties.getReconcileTimeout())
              .get(
                  properties.getReconcileTimeout().toMillis() + GET_MARGIN_MILLIS,
                  TimeUnit.MILLISECONDS);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      log.warn(
          "[agent-operation] reconnect reconcile interrupted, agentId={}, unresolved kept for next"
              + " reconnect",
          agentId,
          exception);
      return;
    } catch (ExecutionException | TimeoutException exception) {
      log.warn(
          "[agent-operation] reconnect reconcile invoke failed, agentId={}, unresolved kept for"
              + " next reconnect",
          agentId,
          exception);
      return;
    }
    if (response.error() != null) {
      log.warn(
          "[agent-operation] reconnect reconcile rejected by agent, agentId={}, error={},"
              + " unresolved kept for next reconnect",
          agentId,
          response.error().message());
      return;
    }
    reconcileOps(agentId, toOpReports(response.result()));
    log.info("[agent-operation] reconnect reconcile finished, agentId={}", agentId);
  }

  public Long snapshotSizeBytes(String slotId, String snapshotRef) {
    List<OperationEntity> rows =
        repository.findBySlotIdAndOpAndStatusIn(
            slotId, OperationType.SNAPSHOT, List.of(OperationStatus.SUCCEEDED));
    for (OperationEntity row : rows) {
      String result = row.getResult();
      if (result == null) {
        continue;
      }
      JsonNode node = objectMapper.readTree(result);
      JsonNode ref = node.get("snapshotRef");
      JsonNode sizeBytes = node.get("sizeBytes");
      if (ref != null && ref.isString() && snapshotRef.equals(ref.asString())) {
        return sizeBytes != null && sizeBytes.isNumber() ? sizeBytes.longValue() : null;
      }
    }
    return null;
  }

  public Optional<AcquireResult> latestSucceededAcquireResult(String slotId) {
    List<OperationEntity> rows =
        repository.findBySlotIdAndOpAndStatusIn(
            slotId, OperationType.ACQUIRE, List.of(OperationStatus.SUCCEEDED));
    return rows.stream()
        .max(
            Comparator.comparing(
                    OperationEntity::getFinishedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(
                    OperationEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
        .map(this::readAcquireResult);
  }

  public Optional<AcquireResult> latestFailedAcquireRecovery(String slotId) {
    List<OperationEntity> rows =
        repository.findBySlotIdAndOpAndStatusIn(
            slotId, OperationType.ACQUIRE, List.of(OperationStatus.FAILED));
    return rows.stream()
        .max(
            Comparator.comparing(
                    OperationEntity::getFinishedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(
                    OperationEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
        .flatMap(this::readFailedAcquireRecovery);
  }

  private Optional<AcquireResult> readFailedAcquireRecovery(OperationEntity row) {
    String result = row.getResult();
    if (result == null) {
      return Optional.empty();
    }
    JsonNode root;
    try {
      root = objectMapper.readTree(result);
    } catch (JacksonException e) {
      throw corruptAcquireRecovery(
          row, "cannot be read as JSON (" + e.getClass().getName() + " at " + locationOf(e) + ")");
    }
    JsonNode error = root.get("error") == null ? root : root.get("error");
    JsonNode recovery = error.get("acquireRecovery");
    if (recovery == null || !recovery.isObject()) {
      return Optional.empty();
    }
    JsonNode resourceName = recovery.get("resourceName");
    if (resourceName == null || !resourceName.isString() || resourceName.asString().isBlank()) {
      throw corruptAcquireRecovery(row, "has a null, blank or non-string resourceName");
    }
    JsonNode credentials = recovery.get("credentials");
    Optional<SlotCredentials> slotCredentials;
    try {
      slotCredentials =
          credentials == null || credentials.isNull()
              ? Optional.empty()
              : Optional.of(objectMapper.convertValue(credentials, SlotCredentials.class));
    } catch (JacksonException e) {
      throw corruptAcquireRecovery(
          row,
          "has unreadable credentials (" + e.getClass().getName() + " at " + locationOf(e) + ")");
    }
    return Optional.of(
        new AcquireResult(slotCredentials.orElse(null), resourceName.asString(), null));
  }

  private AcquireResult readAcquireResult(OperationEntity row) {
    String result = row.getResult();
    if (result == null) {
      throw corruptAcquireResult(row, "has no result");
    }
    AcquireResult out;
    try {
      out = objectMapper.readValue(result, AcquireResult.class);
    } catch (JacksonException e) {

      throw corruptAcquireResult(
          row,
          "cannot be read as AcquireResult ("
              + e.getClass().getName()
              + " at "
              + locationOf(e)
              + ")");
    }
    if (out == null) {
      throw corruptAcquireResult(row, "is JSON null");
    }
    String resourceName = out.resourceName();
    if (resourceName == null || resourceName.isBlank()) {
      throw corruptAcquireResult(row, "has a null or blank resourceName");
    }
    return out;
  }

  private static String locationOf(JacksonException e) {
    TokenStreamLocation location = e.getLocation();
    return location == null || location.getLineNr() < 0
        ? "unknown location"
        : "line " + location.getLineNr() + ", column " + location.getColumnNr();
  }

  private static InternalErrorException corruptAcquireResult(OperationEntity row, String problem) {
    return new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "corrupt SUCCEEDED ACQUIRE journal result "
            + problem
            + ", slotId="
            + row.getSlotId()
            + ", operationId="
            + row.getId()
            + "; expected the agent's AcquireResult JSON with a non-blank resourceName and a"
            + " registered connection subtype — inspect ka_operation before retrying");
  }

  private static InternalErrorException corruptAcquireRecovery(
      OperationEntity row, String problem) {
    return new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "corrupt FAILED ACQUIRE acquireRecovery "
            + problem
            + ", slotId="
            + row.getSlotId()
            + ", operationId="
            + row.getId()
            + "; inspect ka_operation before retrying");
  }

  public CompletableFuture<JsonRpcResponse> invokeAgentMetricsSnapshot(
      String agentId, Duration timeout) {
    return jsonRpcServer.invoke(agentId, AgentMetricsSnapshotter.METHOD, null, timeout);
  }

  public CompletableFuture<Boolean> pushSnapshotRefs(String agentId) {
    List<String> refs = snapshotRepository.findRefsByAgentId(agentId);

    if (embeddedProperties.getEmbeddedId().equals(agentId)) {
      return pushSnapshotRefsEmbedded(refs);
    }
    return jsonRpcServer
        .invoke(agentId, METHOD_RECONCILE_SNAPSHOTS, refs, properties.getReconcileTimeout())
        .handle(
            (response, error) -> {
              if (error != null) {
                log.warn(
                    "[agent-operation] snapshot refs push skipped, agentId={}, refs={}, will"
                        + " re-push on next trigger",
                    agentId,
                    refs.size(),
                    error);
                throw completionPropagation(error);
              }
              if (response.error() != null) {
                log.warn(
                    "[agent-operation] snapshot refs push rejected, agentId={}, refs={},"
                        + " error={}",
                    agentId,
                    refs.size(),
                    response.error().message());
                throw completionPropagation(
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "snapshot refs push rejected: " + response.error().message()));
              }
              boolean skipped = receiptSkipped(response.result());
              log.info(
                  "[agent-operation] snapshot refs pushed, agentId={}, refs={}, skipped={},"
                      + " receipt={}",
                  agentId,
                  refs.size(),
                  skipped,
                  response.result());

              return !skipped;
            });
  }

  private CompletableFuture<Boolean> pushSnapshotRefsEmbedded(List<String> refs) {
    AgentSnapshotReconciler reconciler = embeddedSnapshotReconciler.getIfAvailable();
    AgentStripeExecutor stripes = embeddedStripes.getIfAvailable();
    if (reconciler == null || stripes == null) {
      log.warn(
          "[agent-operation] snapshot refs push failed: {} snapshots are owned by the embedded"
              + " agent but no embedded host is assembled in this process — payload files will"
              + " not be reconciled (enable the embedded host or re-home the snapshots)",
          refs.size());
      CompletableFuture<Boolean> failed = new CompletableFuture<>();
      failed.completeExceptionally(
          new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "embedded agent snapshot refs push has no in-process reconciler"));
      return failed;
    }
    AgentSnapshotReconciler.ReconcileResult receipt =
        reconciler.reconcilePushed(new HashSet<>(refs), () -> stripes.inflight() > 0);
    log.info(
        "[agent-operation] snapshot refs pushed (embedded), refs={}, skipped={}, deleted={}",
        refs.size(),
        receipt.skipped(),
        receipt.deleted().size());
    return CompletableFuture.completedFuture(!receipt.skipped());
  }

  private static boolean receiptSkipped(Object receipt) {
    if (receipt instanceof Map<?, ?> map) {
      return Boolean.TRUE.equals(map.get("skipped"));
    }
    if (receipt instanceof JsonNode node) {
      JsonNode skipped = node.path("skipped");
      return skipped.isBoolean() && skipped.asBoolean();
    }
    return false;
  }

  private List<AgentMessages.OpReport> toOpReports(Object result) {
    try {
      return objectMapper.convertValue(result, new TypeReference<>() {});
    } catch (JacksonException exception) {

      log.warn(
          "[agent-operation] reconcile report payload malformed, kept unresolved, entries={},"
              + " firstOperationId={}, error={}",
          payloadEntryCount(result),
          firstOperationIdOf(result),
          exception.getMessage());
      return List.of();
    }
  }

  private static Integer payloadEntryCount(Object result) {
    if (result instanceof List<?> list) {
      return list.size();
    }
    if (result instanceof JsonNode node && node.isArray()) {
      return node.size();
    }
    return null;
  }

  private static String firstOperationIdOf(Object result) {
    if (result instanceof List<?> list
        && !list.isEmpty()
        && list.getFirst() instanceof Map<?, ?> first
        && first.get("operationId") instanceof String operationId) {
      return operationId;
    }
    if (result instanceof JsonNode node
        && node.isArray()
        && !node.isEmpty()
        && node.get(0).path("operationId").isString()) {
      return node.get(0).path("operationId").asString();
    }
    return null;
  }

  public void recordLateResult(
      String agentId, String operationId, boolean succeeded, String resultJson) {
    OperationEntity operation = repository.findById(operationId).orElse(null);
    if (operation == null) {
      log.warn(
          "[agent-operation] late result for unknown operation ignored, operationId={},"
              + " reportAgent={}",
          operationId,
          agentId);
      return;
    }
    if (!operation.getAgentId().equals(agentId)) {
      log.warn(
          "[agent-operation] late result agent mismatch ignored, operationId={}, rowAgent={},"
              + " reportAgent={}",
          operation.getId(),
          operation.getAgentId(),
          agentId);
      return;
    }
    if (operation.getStatus() == OperationStatus.SENT) {

      int converged =
          repository.updateStatus(
              operationId, UNRESOLVED_STATES, OperationStatus.CANCELLED, Instant.now());
      log.warn(
          "[agent-operation] late result converged in-flight row to cancelled (caller on failure"
              + " path), operationId={}, applied={}",
          operationId,
          converged == 1);
      operation = repository.findById(operationId).orElse(null);
      if (operation == null) {

        log.warn(
            "[agent-operation] late result row vanished during convergence, operationId={}",
            operationId);
        return;
      }
    }
    if (operation.getStatus() == OperationStatus.SENT
        || operation.getStatus() == OperationStatus.DISCONNECTED) {

      log.warn(
          "[agent-operation] late result for unresolved operation ignored (reconcile owns it),"
              + " operationId={}, status={}",
          operationId,
          operation.getStatus());
      return;
    }
    if (operation.getStatus() != OperationStatus.CANCELLED) {

      jsonRpcServer.sendResultAck(operation.getAgentId(), operationId);
      return;
    }
    int recorded = repository.recordCancelledResult(operationId, resultJson);
    jsonRpcServer.sendResultAck(operation.getAgentId(), operationId);
    log.info(
        "[agent-operation] late result recorded, operationId={}, first={}, agentId={}",
        operationId,
        recorded == 1,
        operation.getAgentId());
    if (recorded == 1) {
      if (isPooledAcquire(operation)) {
        notifyPoolLateResult(operation, succeeded, resultJson);
      } else if (succeeded) {
        maybeCompensateAcquire(operation, resultJson);
        maybeCompensateAcquirePhaseProvision(operation);
        if (operation.getOp() == OperationType.SNAPSHOT) {

          pushSnapshotRefs(operation.getAgentId());
        }
      } else {
        maybeCompensateAcquireFailure(operation, resultJson);
        retryAllocatingDeprovisionIfNeeded(operation);
      }
    }
  }

  public void reconcileOps(String agentId, List<AgentMessages.OpReport> reports) {
    for (AgentMessages.OpReport report : reports) {
      if (report == null || report.operationId() == null) {
        log.warn(
            "[agent-operation] reconcile report without operationId ignored, agentId={}", agentId);
        continue;
      }
      OperationEntity operation = ownedReportedOperation("reconcile", agentId, report);
      if (operation == null) {
        continue;
      }
      reconcileOne(agentId, operation, report);
    }
  }

  public void applyAgentResults(String agentId, List<AgentMessages.OpReport> reports) {
    for (AgentMessages.OpReport report : reports) {
      if (report == null || report.operationId() == null) {
        log.warn(
            "[agent-operation] agent.results report without operationId ignored, agentId={}",
            agentId);
        continue;
      }
      if (!"completed".equals(report.state())) {
        log.warn(
            "[agent-operation] agent.results report not in completed state ignored (contract is"
                + " completed-only), operationId={}, state={}, agentId={}",
            report.operationId(),
            report.state(),
            agentId);
        continue;
      }
      OperationEntity operation = ownedReportedOperation("agent.results", agentId, report);
      if (operation == null) {
        continue;
      }
      log.info(
          "[agent-operation] agent.results applying, operationId={}, rowStatus={}, agentId={}",
          operation.getId(),
          operation.getStatus(),
          agentId);
      reconcileCompleted(agentId, operation, report);
    }
  }

  private OperationEntity ownedReportedOperation(
      String source, String agentId, AgentMessages.OpReport report) {
    OperationEntity operation = repository.findById(report.operationId()).orElse(null);
    if (operation == null) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[agent-operation] {} report for unknown operation skipped, operationId={}, agentId={}",
            source,
            report.operationId(),
            agentId);
      }
      return null;
    }
    if (!operation.getAgentId().equals(agentId)) {
      log.warn(
          "[agent-operation] {} report agent mismatch skipped, operationId={}, rowAgent={},"
              + " reportAgent={}",
          source,
          operation.getId(),
          operation.getAgentId(),
          agentId);
      return null;
    }
    return operation;
  }

  public int alertStuckUnresolvedOperations(Instant now) {
    Instant cutoff = now.minus(STUCK_ALERT_THRESHOLD);
    List<OperationEntity> candidates =
        repository.findByStatusInAndCreatedAtBefore(UNRESOLVED_STATES, cutoff);
    int alerted = 0;
    for (OperationEntity candidate : candidates) {
      if (isCompensation(candidate)) {
        continue;
      }
      if (auditEventRepository.existsByEventTypeAndResourceNameAndOccurredAtAfter(
          AuditEventType.AGENT_OPERATION_STUCK.name(), candidate.getId(), Instant.EPOCH)) {
        continue;
      }
      Duration age = Duration.between(candidate.getCreatedAt(), now);
      log.warn(
          "[agent-operation] unresolved operation stuck past threshold (no auto-finalize;"
              + " reconcile/agent.results owns convergence), operationId={}, op={}, slotId={},"
              + " agentId={}, status={}, instanceName={}, createdAt={}, age={}, threshold={}",
          candidate.getId(),
          candidate.getOp(),
          candidate.getSlotId(),
          candidate.getAgentId(),
          candidate.getStatus(),
          candidate.getInstanceName(),
          candidate.getCreatedAt(),
          age,
          STUCK_ALERT_THRESHOLD);
      ObjectNode detail = objectMapper.createObjectNode();
      detail.put("operationId", candidate.getId());
      detail.put("op", candidate.getOp().name());
      detail.put("slotId", candidate.getSlotId());
      detail.put("agentId", candidate.getAgentId());
      detail.put("instanceName", candidate.getInstanceName());
      detail.put("status", candidate.getStatus().name());
      detail.put("age", age.toString());
      detail.put("threshold", STUCK_ALERT_THRESHOLD.toString());
      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.AGENT_OPERATION_STUCK)
              .outcome(AuditEventRecord.OUTCOME_FAILURE)
              .slotId(candidate.getSlotId())
              .operator("system")
              .triggerSource(TriggerSource.SWEEPER)
              .resourceName(candidate.getId())
              .failureReason("agent operation unresolved past stuck threshold")
              .detailJson(objectMapper.writeValueAsString(detail))
              .build());
      alerted++;
    }
    return alerted;
  }

  public int flagStaleCompensations(Instant now) {
    Instant cutoff =
        now.minus(properties.resolveOperationTimeout(OperationType.DEPROVISION, false));
    List<OperationEntity> candidates =
        repository.findByOpAndStatusAndCreatedAtBefore(
            OperationType.DEPROVISION, OperationStatus.DISCONNECTED, cutoff);
    int flagged = 0;
    for (OperationEntity candidate : candidates) {
      if (!isCompensation(candidate)) {
        continue;
      }
      int cancelled =
          repository.updateStatus(
              candidate.getId(),
              List.of(OperationStatus.DISCONNECTED),
              OperationStatus.CANCELLED,
              now);
      if (cancelled == 1) {
        auditCompensationFailure(candidate, DISCONNECTED_TIMEOUT_REASON, TriggerSource.SWEEPER);
        flagged++;
        log.warn(
            "[agent-operation] stale disconnected compensation cancelled, operationId={},"
                + " slotId={}, agentId={}, instanceName={}, createdAt={}, cutoff={}",
            candidate.getId(),
            candidate.getSlotId(),
            candidate.getAgentId(),
            candidate.getInstanceName(),
            candidate.getCreatedAt(),
            cutoff);
      }
    }
    return flagged;
  }

  public List<OperationEntity> findExpiredTerminalBatch(
      List<OperationStatus> statuses, Instant cutoff, int limit) {
    return repository.findByStatusInAndFinishedAtBefore(statuses, cutoff, Limit.of(limit));
  }

  public int deleteExpiredTerminalRows(Collection<String> ids) {
    if (ids.isEmpty()) {
      return 0;
    }
    return repository.deleteByIdIn(ids);
  }

  private Finalization finalizeFromResponse(
      OperationEntity operation, Duration timeout, boolean succeeded, String resultJson) {
    boolean failedCompensation = !succeeded && isCompensation(operation);
    OperationStatus recordedStatus =
        succeeded
            ? OperationStatus.SUCCEEDED
            : failedCompensation ? OperationStatus.CANCELLED : OperationStatus.FAILED;
    int completed =
        repository.complete(
            operation.getId(), UNRESOLVED_STATES, recordedStatus, resultJson, Instant.now());
    if (completed == 1) {
      jsonRpcServer.sendResultAck(operation.getAgentId(), operation.getId());
      if (failedCompensation) {
        auditCompensationFailure(operation, RESULT_FAILED_REASON, TriggerSource.API);
        log.warn(
            "[agent-operation] compensation failed and was cancelled, operationId={}, slotId={},"
                + " agentId={}, instanceName={}",
            operation.getId(),
            operation.getSlotId(),
            operation.getAgentId(),
            operation.getInstanceName());
        return new Finalization(true, null);
      }
      log.info(
          "[agent-operation] result recorded, operationId={}, status={}, agentId={}",
          operation.getId(),
          recordedStatus,
          operation.getAgentId());
      if (!succeeded) {
        throw failureFrom(resultJson);
      }
      return new Finalization(true, resultJson);
    }

    OperationEntity current = requireOperation(operation.getId());
    if (current.getStatus() == OperationStatus.CANCELLED) {
      int recorded = repository.recordCancelledResult(current.getId(), resultJson);
      jsonRpcServer.sendResultAck(current.getAgentId(), current.getId());
      if (recorded == 1) {
        if (isPooledAcquire(current)) {
          notifyPoolLateResult(current, succeeded, resultJson);
        } else if (succeeded) {
          maybeCompensateAcquire(current, resultJson);
          maybeCompensateAcquirePhaseProvision(current);
        } else {
          maybeCompensateAcquireFailure(current, resultJson);
          retryAllocatingDeprovisionIfNeeded(current);
        }
      }
      throw timeoutException(current.getId(), current.getOp(), timeout, null);
    }
    if (current.getStatus() == OperationStatus.SUCCEEDED
        || current.getStatus() == OperationStatus.FAILED) {

      jsonRpcServer.sendResultAck(current.getAgentId(), current.getId());
      log.info(
          "[agent-operation] result already finalized, operationId={}, status={}",
          current.getId(),
          current.getStatus());
      if (!succeeded) {
        throw failureFrom(resultJson);
      }
      return new Finalization(false, current.getResult());
    }
    throw new InternalErrorException(
        KailashErrorCode.INTERNAL_ERROR,
        "agent operation completion was not applied, operationId=" + operation.getId());
  }

  private void reconcileOne(
      String agentId, OperationEntity operation, AgentMessages.OpReport report) {
    switch (report.state() == null ? "" : report.state()) {
      case "notReceived" -> {
        int cancelled =
            repository.updateStatus(
                operation.getId(), UNRESOLVED_STATES, OperationStatus.CANCELLED, Instant.now());
        if (cancelled == 1) {
          log.info(
              "[agent-operation] reconcile notReceived cancelled, operationId={}, agentId={}",
              operation.getId(),
              agentId);
          retryAllocatingDeprovisionIfNeeded(operation);
        }
      }
      case "inflight" ->

          log.info(
              "[agent-operation] reconcile inflight kept unresolved, operationId={}, status={},"
                  + " agentId={} (result expected via agent.results)",
              operation.getId(),
              operation.getStatus(),
              agentId);
      case "completed" -> reconcileCompleted(agentId, operation, report);
      default ->
          log.warn(
              "[agent-operation] unknown reconcile state, operationId={}, state={}, agentId={}",
              operation.getId(),
              report.state(),
              agentId);
    }
  }

  private void reconcileCompleted(
      String agentId, OperationEntity operation, AgentMessages.OpReport report) {
    boolean succeeded = "SUCCEEDED".equals(report.outcome());
    if (!succeeded && !"FAILED".equals(report.outcome())) {
      log.warn(
          "[agent-operation] reconcile completed report without valid outcome skipped,"
              + " operationId={}, outcome={}, agentId={}",
          operation.getId(),
          report.outcome(),
          agentId);
      return;
    }
    Duration timeout = resolveOperationTimeout(operation.getOp(), false, operation.getPayload());
    try {
      Finalization finalization =
          finalizeFromResponse(operation, timeout, succeeded, report.result());
      if (finalization.applied() && succeeded && operation.getOp() == OperationType.ACQUIRE) {
        if (isPooledAcquire(operation)) {
          notifyPoolLateResult(operation, true, report.result());
        } else {

          maybeCompensateAcquire(operation, report.result());
        }
      }
      if (finalization.applied() && succeeded) {
        maybeCompensateAcquirePhaseProvision(operation);
      }
    } catch (BaseException | UnsupportedOperationException exception) {

      if (!succeeded) {
        if (isPooledAcquire(operation)) {
          notifyPoolLateResult(operation, false, report.result());
        } else {
          maybeCompensateAcquireFailure(operation, report.result());
          retryAllocatingDeprovisionIfNeeded(operation);
        }
      }

      log.warn(
          "[agent-operation] reconcile completed with failure, operationId={}, agentId={}",
          operation.getId(),
          agentId,
          exception);
    }
  }

  private void maybeCompensateAcquire(OperationEntity operation, String resultJson) {
    ReentrantLock lock = compensationLock(operation.getSlotId());
    lock.lock();
    try {
      maybeCompensateAcquireLocked(operation, resultJson);
    } finally {
      lock.unlock();
    }
  }

  private void maybeCompensateAcquireLocked(OperationEntity operation, String resultJson) {
    if (operation.getOp() != OperationType.ACQUIRE
        || resultJson == null
        || isPooledAcquire(operation)) {
      return;
    }
    JsonNode result = objectMapper.readTree(resultJson);
    JsonNode resourceNameNode = result.get("resourceName");
    if (resourceNameNode == null || !resourceNameNode.isString()) {
      log.warn(
          "[agent-operation] cancelled ACQUIRE reported success without resourceName; no"
              + " compensation possible, cancelledOperationId={}, agentId={}, instanceName={}",
          operation.getId(),
          operation.getAgentId(),
          operation.getInstanceName());
      return;
    }
    String resourceName = resourceNameNode.asString();
    if (resourceName.isBlank() || hasActiveDeprovision(operation, resourceName)) {
      return;
    }
    dispatchAcquireCompensation(
        operation, resourceName, slotUsernameOf(result), "late ACQUIRE success");
  }

  private void maybeCompensateAcquirePhaseProvision(OperationEntity operation) {
    ReentrantLock lock = compensationLock(operation.getSlotId());
    lock.lock();
    try {
      maybeCompensateAcquirePhaseProvisionLocked(operation);
    } finally {
      lock.unlock();
    }
  }

  private void maybeCompensateAcquirePhaseProvisionLocked(OperationEntity operation) {
    if (operation.getOp() != OperationType.PROVISION) {
      return;
    }
    Optional<SlotEntity> found = slotRepository.findById(operation.getSlotId());
    if (found.isEmpty()) {
      return;
    }
    SlotEntity slot = found.get();
    if (slot.getStatus() != SlotStatus.ALLOCATING || slot.getResourceName() == null) {
      return;
    }
    String resourceName = slot.getResourceName();
    if (resourceName.isBlank() || hasActiveDeprovision(operation, resourceName)) {
      return;
    }
    SlotCredentials credentials = slot.getCredentials();
    String slotUsername = credentials == null ? null : credentials.username();
    Long credentialGroupId = slot.getCredentialGroupId();
    JsonNode credentialGroupNode =
        credentialGroupId == null ? null : objectMapper.valueToTree(credentialGroupId);
    dispatchCompensation(
        operation,
        slot.getCategory(),
        objectMapper.valueToTree(slot.getSpec()),
        credentialGroupNode,
        slot.getTenantId(),
        resourceName,
        slotUsername,
        "late acquire-phase PROVISION success");
  }

  private void retryAllocatingDeprovisionIfNeeded(OperationEntity operation) {
    ReentrantLock lock = compensationLock(operation.getSlotId());
    lock.lock();
    try {
      retryAllocatingDeprovisionIfNeededLocked(operation);
    } finally {
      lock.unlock();
    }
  }

  private void retryAllocatingDeprovisionIfNeededLocked(OperationEntity operation) {
    if (operation.getOp() != OperationType.DEPROVISION || isCompensation(operation)) {
      return;
    }
    Optional<SlotEntity> found = slotRepository.findById(operation.getSlotId());
    if (found.isEmpty()) {
      return;
    }
    SlotEntity slot = found.get();
    if (slot.getStatus() != SlotStatus.ALLOCATING || slot.getResourceName() == null) {
      return;
    }
    JsonNode payload = objectMapper.readTree(operation.getPayload());
    JsonNode resourceNameNode = payload.get("resourceName");
    if (resourceNameNode == null
        || !resourceNameNode.isString()
        || !slot.getResourceName().equals(resourceNameNode.asString())
        || hasActiveDeprovision(operation, slot.getResourceName())) {
      return;
    }
    JsonNode slotUsernameNode = payload.get("slotUsername");
    String slotUsername =
        slotUsernameNode == null || !slotUsernameNode.isString()
            ? null
            : slotUsernameNode.asString();
    dispatchCompensation(
        operation,
        requiredField(payload, "category", "DEPROVISION payload").asString(),
        requiredField(payload, "spec", "DEPROVISION payload"),
        payload.get("credentialGroupId"),
        tenantIdOf(payload),
        slot.getResourceName(),
        slotUsername,
        "retry abort DEPROVISION for ALLOCATING slot");
  }

  private void maybeCompensateAcquireFailure(OperationEntity operation, String resultJson) {
    ReentrantLock lock = compensationLock(operation.getSlotId());
    lock.lock();
    try {
      maybeCompensateAcquireFailureLocked(operation, resultJson);
    } finally {
      lock.unlock();
    }
  }

  private void maybeCompensateAcquireFailureLocked(OperationEntity operation, String resultJson) {
    if (operation.getOp() != OperationType.ACQUIRE || resultJson == null) {
      return;
    }
    JsonNode result = objectMapper.readTree(resultJson);
    JsonNode error = result.get("error") == null ? result : result.get("error");
    JsonNode recovery = error.get("acquireRecovery");
    if (recovery == null || !recovery.isObject()) {
      return;
    }
    JsonNode resourceNameNode = recovery.get("resourceName");
    if (resourceNameNode == null
        || !resourceNameNode.isString()
        || resourceNameNode.asString().isBlank()) {
      log.warn(
          "[agent-operation] cancelled ACQUIRE failure carries malformed acquireRecovery; no"
              + " compensation possible, cancelledOperationId={}, agentId={}, instanceName={}",
          operation.getId(),
          operation.getAgentId(),
          operation.getInstanceName());
      return;
    }
    String resourceName = resourceNameNode.asString();
    if (hasActiveDeprovision(operation, resourceName)) {
      return;
    }
    dispatchAcquireCompensation(
        operation, resourceName, slotUsernameOf(recovery), "late ACQUIRE cleanup failure");
  }

  private void dispatchAcquireCompensation(
      OperationEntity operation, String resourceName, String slotUsername, String reason) {
    JsonNode acquirePayload = objectMapper.readTree(operation.getPayload());
    dispatchCompensation(
        operation,
        requiredField(acquirePayload, "category", "ACQUIRE payload").asString(),
        requiredField(acquirePayload, "spec", "ACQUIRE payload"),
        acquirePayload.get("credentialGroupId"),
        tenantIdOf(acquirePayload),
        resourceName,
        slotUsername,
        reason);
  }

  private void dispatchCompensation(
      OperationEntity operation,
      String category,
      JsonNode spec,
      JsonNode credentialGroupId,
      String tenantId,
      String resourceName,
      String slotUsername,
      String reason) {
    ObjectNode compensationPayload = objectMapper.createObjectNode();
    compensationPayload.put("category", category);
    compensationPayload.set("spec", spec);
    if (credentialGroupId == null) {
      compensationPayload.putNull("credentialGroupId");
    } else {
      compensationPayload.set("credentialGroupId", credentialGroupId);
    }
    compensationPayload.put("resourceName", resourceName);
    if (tenantId == null) {
      compensationPayload.putNull("tenantId");
    } else {
      compensationPayload.put("tenantId", tenantId);
    }
    if (slotUsername == null) {
      compensationPayload.putNull("slotUsername");
      log.warn(
          "[agent-operation] compensation created without slotUsername; driver may reject cleanup,"
              + " cancelledOperationId={}, agentId={}, instanceName={}, resourceName={}, reason={}",
          operation.getId(),
          operation.getAgentId(),
          operation.getInstanceName(),
          resourceName,
          reason);
    } else {
      compensationPayload.put("slotUsername", slotUsername);
    }
    compensationPayload.put("compensation", true);
    OperationEntity compensation =
        repository.save(
            newOperation(
                OperationType.DEPROVISION,
                operation.getSlotId(),
                operation.getAgentId(),
                operation.getInstanceName(),
                objectMapper.writeValueAsString(compensationPayload)));
    log.info(
        "[agent-operation] compensation created, cancelledOperationId={},"
            + " compensationOperationId={}, agentId={}, instanceName={}, reason={}",
        operation.getId(),
        compensation.getId(),
        operation.getAgentId(),
        operation.getInstanceName(),
        reason);
    dispatchCompensation(compensation);
  }

  private static String tenantIdOf(JsonNode payload) {
    JsonNode tenantId = payload.get("tenantId");
    return tenantId == null || !tenantId.isString() ? null : tenantId.asString();
  }

  private void dispatchCompensation(OperationEntity compensation) {
    Duration timeout =
        resolveOperationTimeout(OperationType.DEPROVISION, false, compensation.getPayload());
    CompletableFuture<JsonRpcResponse> pending =
        jsonRpcServer.invoke(
            compensation.getAgentId(),
            rpcMethod(OperationType.DEPROVISION),
            rpcParams(
                compensation.getId(),
                compensation.getSlotId(),
                compensation.getInstanceName(),
                compensation.getPayload()),
            timeout,
            compensation.getId());
    pending.whenComplete(
        (response, error) -> {
          if (error != null) {
            completeCompensationDispatchFailure(compensation, timeout, error);
            return;
          }
          try {
            boolean succeeded = response.error() == null;
            finalizeFromResponse(
                compensation,
                timeout,
                succeeded,
                responseResultJson(response, compensation.getOp()));
          } catch (BaseException | UnsupportedOperationException exception) {

            log.warn(
                "[agent-operation] compensation dispatch finished with failure,"
                    + " operationId={}, agentId={}",
                compensation.getId(),
                compensation.getAgentId(),
                exception);
          }
        });
  }

  private void completeCompensationDispatchFailure(
      OperationEntity compensation, Duration timeout, Throwable error) {
    IjsonrpcErrorCode code = rpcErrorCode(error);
    if (code == IjsonrpcErrorCode.NO_CONNECTION || code == IjsonrpcErrorCode.CONNECTION_FAILED) {
      int disconnected =
          repository.updateStatus(
              compensation.getId(),
              List.of(OperationStatus.SENT),
              OperationStatus.DISCONNECTED,
              null);
      log.warn(
          "[agent-operation] compensation dispatch disconnected, operationId={}, agentId={},"
              + " applied={}, code={}",
          compensation.getId(),
          compensation.getAgentId(),
          disconnected == 1,
          code);
      return;
    }

    String reason;
    String outcome;
    if (code == IjsonrpcErrorCode.MESSAGE_TOO_LARGE) {
      reason = DISPATCH_MESSAGE_TOO_LARGE_REASON;
      outcome = "rejected (message too large, request was not sent)";
    } else if (code == IjsonrpcErrorCode.RESPONSE_TOO_LARGE) {
      reason = DISPATCH_RESPONSE_TOO_LARGE_REASON;
      outcome = "rejected (response too large, instruction may have executed)";
    } else {
      reason = DISPATCH_TIMEOUT_REASON;
      outcome = "timed out";
    }
    int cancelled =
        repository.updateStatus(
            compensation.getId(), UNRESOLVED_STATES, OperationStatus.CANCELLED, Instant.now());
    if (cancelled == 1) {

      auditCompensationFailure(compensation, reason, TriggerSource.API);
      if (code == IjsonrpcErrorCode.RESPONSE_TOO_LARGE) {

        jsonRpcServer.sendResultAck(compensation.getAgentId(), compensation.getId());
      }
    }
    log.warn(
        "[agent-operation] compensation dispatch {} and was cancelled, operationId={},"
            + " agentId={}, applied={}, timeout={}, code={}",
        outcome,
        compensation.getId(),
        compensation.getAgentId(),
        cancelled == 1,
        timeout,
        code,
        error);
  }

  private BaseException invokeFailed(
      String operationId,
      String agentId,
      OperationType operationType,
      Duration timeout,
      Throwable exception) {
    RpcFailure failure = rpcFailure(exception);
    IjsonrpcErrorCode code = failure.code();
    if (code == IjsonrpcErrorCode.NO_CONNECTION) {

      repository.deleteById(operationId);
      log.warn(
          "[agent-operation] dispatch rejected, agent not connected, operationId={}, agentId={}",
          operationId,
          agentId);
      return new ServiceUnavailableException(
          AgentErrorCode.DISCONNECTED, "agent not connected: " + agentId);
    }
    if (code == IjsonrpcErrorCode.MESSAGE_TOO_LARGE) {

      repository.deleteById(operationId);
      log.warn(
          "[agent-operation] dispatch rejected, message too large, operationId={}, agentId={},"
              + " op={}, detail={}",
          operationId,
          agentId,
          operationType,
          exception.getMessage());
      return new UnprocessableEntityException(
          AgentErrorCode.AGENT_MESSAGE_TOO_LARGE,
          new Object[] {failure.bytes(), failure.limit(), operationType.name()});
    }
    if (code == IjsonrpcErrorCode.RESPONSE_TOO_LARGE) {

      String resultJson =
          responseTooLargeResultJson(
              failure.bytes(), failure.limit(), exception.getMessage(), operationType.name());
      int completed =
          repository.complete(
              operationId, UNRESOLVED_STATES, OperationStatus.FAILED, resultJson, Instant.now());
      jsonRpcServer.sendResultAck(agentId, operationId);
      log.warn(
          "[agent-operation] inbound response too large, operationId={}, agentId={}, applied={},"
              + " bytes={}, limit={}",
          operationId,
          agentId,
          completed == 1,
          failure.bytes(),
          failure.limit());
      return new BadGatewayException(
          AgentErrorCode.AGENT_RESPONSE_TOO_LARGE,
          new Object[] {failure.bytes(), failure.limit(), operationType.name()});
    }
    if (code == IjsonrpcErrorCode.CONNECTION_FAILED) {

      int disconnected =
          repository.updateStatus(
              operationId, List.of(OperationStatus.SENT), OperationStatus.DISCONNECTED, null);
      log.warn(
          "[agent-operation] dispatch disconnected in-flight, operationId={}, agentId={},"
              + " applied={}",
          operationId,
          agentId,
          disconnected == 1);
      return new ServiceUnavailableException(
          AgentErrorCode.DISCONNECTED, "agent disconnected in-flight: " + agentId, exception);
    }

    markCancelled(operationId, operationType);
    return timeoutException(operationId, operationType, timeout, exception);
  }

  private void markCancelled(String operationId, OperationType operationType) {
    int cancelled =
        repository.updateStatus(
            operationId, UNRESOLVED_STATES, OperationStatus.CANCELLED, Instant.now());
    if (cancelled == 1) {
      log.warn(
          "[agent-operation] wait timed out, operationId={}, op={}", operationId, operationType);
    }
  }

  private OperationEntity newOperation(
      OperationType op, String slotId, String agentId, String instanceName, String payloadJson) {
    OperationEntity operation = new OperationEntity();
    operation.setId(NanoIdGenerator.next("op-"));
    operation.setSlotId(slotId);
    operation.setOp(op);
    operation.setAgentId(agentId);
    operation.setInstanceName(instanceName);
    operation.setPayload(payloadJson);
    operation.setStatus(OperationStatus.SENT);
    operation.setCreatedAt(Instant.now());
    return operation;
  }

  private OperationEntity requireOperation(String operationId) {
    return repository
        .findById(operationId)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    KailashErrorCode.INTERNAL_ERROR,
                    "agent operation disappeared while finalizing, operationId=" + operationId));
  }

  private BaseException failureFrom(String resultJson) {
    JsonNode result = objectMapper.readTree(resultJson);
    JsonNode error = requiredField(result, "error", "FAILED result");
    JsonNode httpStatus = requiredField(error, "httpStatus", "FAILED error");
    if (!httpStatus.isNumber()) {
      throw malformedResult("FAILED error.httpStatus must be a number");
    }
    JsonNode messageKey = requiredField(error, "messageKey", "FAILED error");
    JsonNode message = error.get("message");
    String key = messageKey.asString(null);
    String text = message == null || message.isNull() ? null : message.asString(null);
    Object[] args = argsOf(error.get("args"));
    JsonNode credentialGroupInProgress = error.get("credentialGroupInProgress");
    if (httpStatus.asInt() == 409
        && SlotErrorCode.SLOT_TRANSITIONAL.messageKey().equals(key)
        && credentialGroupInProgress != null
        && credentialGroupInProgress.isBoolean()
        && credentialGroupInProgress.asBoolean()) {
      return withAcquireRecovery(
          new CredentialGroupInProgressException(SlotErrorCode.SLOT_TRANSITIONAL, text), error);
    }

    if (UnsupportedOperationException.class.getName().equals(key)) {
      throw withAcquireRecovery(
          unsupported(text == null ? "agent operation unsupported (driver contract)" : text),
          error);
    }
    return withAcquireRecovery(remoteFailure(httpStatus.asInt(), key, text, args), error);
  }

  private <T extends Throwable> T withAcquireRecovery(T failure, JsonNode error) {
    JsonNode recovery = error.get("acquireRecovery");
    if (recovery == null || !recovery.isObject()) {
      return failure;
    }
    JsonNode resourceName = recovery.get("resourceName");
    if (resourceName == null || !resourceName.isString() || resourceName.asString().isBlank()) {
      log.warn("[agent-operation] FAILED result carries malformed acquireRecovery.resourceName");
      return failure;
    }
    JsonNode credentials = recovery.get("credentials");
    SlotCredentials slotCredentials =
        credentials == null || credentials.isNull()
            ? null
            : objectMapper.convertValue(credentials, SlotCredentials.class);
    failure.addSuppressed(
        new AcquireRecoveryException(
            new AcquireResult(slotCredentials, resourceName.asString(), null)));
    return failure;
  }

  private static UnsupportedOperationException unsupported(String message) {
    return new UnsupportedOperationException(message);
  }

  private static CompletionException completionPropagation(Throwable cause) {
    return new CompletionException(cause);
  }

  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
  @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(
      value = "PZLA_PREFER_ZERO_LENGTH_ARRAYS",
      justification =
          "null 与空数组语义有别（null=wire 无 args 字段→overrideMessage 构造；空数组=有字段但空→参数化构造），"
              + "返回 null 是 remoteFailure 的构造形态分流信号，返回零长数组会翻转保真语义")
  private Object[] argsOf(JsonNode args) {
    if (args == null || args.isNull() || !args.isArray()) {

      return null;
    }
    return objectMapper.convertValue(args, Object[].class);
  }

  private static BaseException remoteFailure(
      int httpStatus, String messageKey, String message, Object[] args) {
    ErrorCode matched = matchRemoteErrorCode(httpStatus, messageKey);
    if (args != null) {
      return exceptionForArgs(
          httpStatus, matched != null ? matched : fallbackRemoteCode(httpStatus), args);
    }
    String detail = matched != null ? message : keyPrefixedMessage(messageKey, message);
    return exceptionForMessage(
        httpStatus, matched != null ? matched : fallbackRemoteCode(httpStatus), detail);
  }

  private static ErrorCode matchRemoteErrorCode(int httpStatus, String messageKey) {
    for (ErrorCode[] registry : REMOTE_ERROR_CODE_REGISTRIES) {
      for (ErrorCode code : registry) {
        if (code.httpStatus() == httpStatus && code.messageKey().equals(messageKey)) {
          return code;
        }
      }
    }
    return null;
  }

  private static String keyPrefixedMessage(String messageKey, String message) {
    return message == null ? "[" + messageKey + "]" : "[" + messageKey + "] " + message;
  }

  @SuppressWarnings("PMD.CyclomaticComplexity")
  private static BaseException exceptionForMessage(
      int httpStatus, ErrorCode errorCode, String detail) {
    return switch (httpStatus) {
      case 400 -> new BadRequestException(errorCode, detail);
      case 401 -> new UnauthorizedException(errorCode, detail);
      case 403 -> new ForbiddenException(errorCode, detail);
      case 404 -> new NotFoundException(errorCode, detail);
      case 409 -> new ConflictException(errorCode, detail);
      case 410 -> new BusinessException(errorCode, detail);
      case 422 -> new UnprocessableEntityException(errorCode, detail);
      case 429 -> new RateLimitException(errorCode, detail);
      case 500 -> new InternalErrorException(errorCode, detail);
      case 502 -> new BadGatewayException(errorCode, detail);
      case 503 -> new ServiceUnavailableException(errorCode, detail);
      case 504 -> new GatewayTimeoutException(errorCode, detail);
      default -> new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, detail);
    };
  }

  @SuppressWarnings("PMD.CyclomaticComplexity")
  private static BaseException exceptionForArgs(
      int httpStatus, ErrorCode errorCode, Object[] args) {
    return switch (httpStatus) {
      case 400 -> new BadRequestException(errorCode, args);
      case 401 -> new UnauthorizedException(errorCode, args);
      case 403 -> new ForbiddenException(errorCode, args);
      case 404 -> new NotFoundException(errorCode, args);
      case 409 -> new ConflictException(errorCode, args);
      case 410 -> new BusinessException(errorCode, args);
      case 422 -> new UnprocessableEntityException(errorCode, args);
      case 429 -> new RateLimitException(errorCode, args);
      case 500 -> new InternalErrorException(errorCode, args);
      case 502 -> new BadGatewayException(errorCode, args);
      case 503 -> new ServiceUnavailableException(errorCode, args);
      case 504 -> new GatewayTimeoutException(errorCode, args);
      default -> new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, args);
    };
  }

  private static ErrorCode fallbackRemoteCode(int httpStatus) {
    return switch (httpStatus) {
      case 400 -> KailashErrorCode.INVALID_ARGUMENT;
      case 401 -> AuthErrorCode.UNAUTHENTICATED;
      case 403 -> AuthErrorCode.FORBIDDEN;
      case 404 -> SystemErrorCode.RESOURCE_NOT_FOUND;
      case 409 -> SystemErrorCode.CONCURRENT_MODIFICATION;
      case 410 -> SlotErrorCode.SLOT_TTL_EXPIRED;
      case 422 -> KailashErrorCode.UNPROCESSABLE_ENTITY;
      case 429 -> KailashErrorCode.RATE_LIMITED;
      case 500 -> SystemErrorCode.INTERNAL_ERROR;
      case 502 -> KailashErrorCode.BAD_GATEWAY;
      case 504 -> KailashErrorCode.GATEWAY_TIMEOUT;
      default -> KailashErrorCode.SERVICE_UNAVAILABLE;
    };
  }

  private ReentrantLock compensationLock(String slotId) {
    return compensationLocks[Math.floorMod(slotId.hashCode(), compensationLocks.length)];
  }

  private boolean hasActiveDeprovision(OperationEntity operation, String resourceName) {
    List<OperationEntity> active =
        repository.findBySlotIdAndOpAndStatusIn(
            operation.getSlotId(), OperationType.DEPROVISION, UNRESOLVED_STATES);
    for (OperationEntity candidate : active) {
      JsonNode candidateResource =
          objectMapper.readTree(candidate.getPayload()).get("resourceName");
      if (candidateResource != null
          && candidateResource.isString()
          && resourceName.equals(candidateResource.asString())) {
        return true;
      }
    }
    return false;
  }

  private boolean isCompensation(OperationEntity operation) {
    if (operation.getOp() != OperationType.DEPROVISION) {
      return false;
    }
    JsonNode marker = objectMapper.readTree(operation.getPayload()).get("compensation");
    return marker != null && marker.isBoolean() && marker.asBoolean();
  }

  private static String slotUsernameOf(JsonNode result) {
    JsonNode credentials = result.get("credentials");
    JsonNode username = credentials == null ? null : credentials.get("username");
    if (username == null || !username.isString() || username.asString().isBlank()) {
      return null;
    }
    return username.asString();
  }

  private void auditCompensationFailure(
      OperationEntity operation, String reason, TriggerSource triggerSource) {
    JsonNode payload = objectMapper.readTree(operation.getPayload());
    ObjectNode detail = objectMapper.createObjectNode();
    detail.put("reason", reason);
    detail.put("operationId", operation.getId());
    detail.put("slotId", operation.getSlotId());
    detail.put("agentId", operation.getAgentId());
    detail.put("instanceName", operation.getInstanceName());
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_COMPENSATION_FAILED)
            .outcome(AuditEventRecord.OUTCOME_FAILURE)
            .slotId(operation.getSlotId())
            .category(payload.path("category").asString(null))
            .operator(triggerSource == TriggerSource.SWEEPER ? "system" : operation.getAgentId())
            .triggerSource(triggerSource)
            .failureReason(reason)
            .resourceName(payload.path("resourceName").asString(null))
            .detailJson(objectMapper.writeValueAsString(detail))
            .build());
  }

  private static String rpcMethod(OperationType operationType) {
    return "slot." + operationType.name().toLowerCase(Locale.ROOT);
  }

  private ObjectNode rpcParams(
      String operationId, String slotId, String instanceName, String payloadJson) {
    ObjectNode params = objectMapper.createObjectNode();
    params.put("operationId", operationId);
    params.put("slotId", slotId);
    params.put("instanceName", instanceName);
    params.put("payload", payloadJson);
    return params;
  }

  private String responseResultJson(JsonRpcResponse response, OperationType operationType) {
    if (response.error() == null) {
      Object result = response.result();
      return result == null ? null : objectMapper.writeValueAsString(result);
    }
    JsonRpcError error = response.error();
    String target = operationType == null ? "UNKNOWN" : operationType.name();
    if (error.code() == JsonRpcError.RESPONSE_TOO_LARGE) {
      return responseTooLargeResultJson(response, target);
    }
    if (error.code() == JsonRpcError.REQUEST_TOO_LARGE) {
      return requestTooLargeResultJson(response, target);
    }
    JsonNode data = error.data() == null ? null : objectMapper.valueToTree(error.data());
    if (data == null || !data.isObject()) {
      throw malformedResult("FAILED rpc error.data must be an object {httpStatus, messageKey}");
    }
    ObjectNode wrapper = objectMapper.createObjectNode();
    wrapper.set("error", data);
    return objectMapper.writeValueAsString(wrapper);
  }

  private String responseTooLargeResultJson(JsonRpcResponse response, String target) {
    JsonRpcError error = response.error();
    JsonNode sizeData = error.data() == null ? null : objectMapper.valueToTree(error.data());
    if (sizeData == null || !sizeData.isObject()) {
      throw malformedResult("RESPONSE_TOO_LARGE error.data must be an object {bytes, limit}");
    }
    JsonNode bytes = requiredField(sizeData, "bytes", "RESPONSE_TOO_LARGE error.data");
    JsonNode limit = requiredField(sizeData, "limit", "RESPONSE_TOO_LARGE error.data");
    if (!bytes.isNumber() || !limit.isNumber()) {
      throw malformedResult("RESPONSE_TOO_LARGE error.data bytes/limit must be numbers");
    }
    return responseTooLargeResultJson(
        bytes.longValue(), limit.longValue(), error.message(), target);
  }

  private String responseTooLargeResultJson(long bytes, long limit, String message, String target) {
    ObjectNode data = objectMapper.createObjectNode();
    data.put("httpStatus", AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.httpStatus());
    data.put("messageKey", AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.messageKey());
    data.put("message", message);
    data.set("args", objectMapper.valueToTree(new Object[] {bytes, limit, target}));
    ObjectNode wrapper = objectMapper.createObjectNode();
    wrapper.set("error", data);
    return objectMapper.writeValueAsString(wrapper);
  }

  private String requestTooLargeResultJson(JsonRpcResponse response, String target) {
    JsonRpcError error = response.error();
    JsonNode sizeData = error.data() == null ? null : objectMapper.valueToTree(error.data());
    if (sizeData == null || !sizeData.isObject()) {
      throw malformedResult("REQUEST_TOO_LARGE error.data must be an object {bytes, limit}");
    }
    JsonNode bytes = requiredField(sizeData, "bytes", "REQUEST_TOO_LARGE error.data");
    JsonNode limit = requiredField(sizeData, "limit", "REQUEST_TOO_LARGE error.data");
    if (!bytes.isNumber() || !limit.isNumber()) {
      throw malformedResult("REQUEST_TOO_LARGE error.data bytes/limit must be numbers");
    }
    ObjectNode data = objectMapper.createObjectNode();
    data.put("httpStatus", AgentErrorCode.AGENT_MESSAGE_TOO_LARGE.httpStatus());
    data.put("messageKey", AgentErrorCode.AGENT_MESSAGE_TOO_LARGE.messageKey());
    data.put("message", error.message());
    data.set(
        "args",
        objectMapper.valueToTree(new Object[] {bytes.longValue(), limit.longValue(), target}));
    ObjectNode wrapper = objectMapper.createObjectNode();
    wrapper.set("error", data);
    return objectMapper.writeValueAsString(wrapper);
  }

  static IjsonrpcErrorCode rpcErrorCode(Throwable throwable) {
    return rpcFailure(throwable).code();
  }

  private record RpcFailure(IjsonrpcErrorCode code, long bytes, long limit) {}

  private static RpcFailure rpcFailure(Throwable throwable) {
    Throwable current = throwable;
    for (int depth = 0; current != null && depth < 8; depth++) {
      if (current instanceof JsonRpcException jsonRpcException
          && jsonRpcException.getErrorCode() instanceof IjsonrpcErrorCode code) {
        return new RpcFailure(
            code, jsonRpcException.messageBytes(), jsonRpcException.messageLimit());
      }
      current = current.getCause();
    }
    return new RpcFailure(null, -1, -1);
  }

  private Duration resolveOperationTimeout(
      OperationType operationType, boolean acquireWithSnapshot, String payloadJson) {
    if (operationType == OperationType.DEPROVISION && hasPoolRecycle(payloadJson)) {
      return poolProperties.getOperationTimeouts().getPoolRecycle();
    }
    return properties.resolveOperationTimeout(operationType, acquireWithSnapshot);
  }

  private boolean hasPoolRecycle(String payloadJson) {
    JsonNode action = objectMapper.readTree(payloadJson).get("poolAction");
    return action != null && action.isString() && "RECYCLE".equals(action.asString());
  }

  private boolean isPooledAcquire(OperationEntity operation) {
    if (operation.getOp() != OperationType.ACQUIRE) {
      return false;
    }
    JsonNode payload = objectMapper.readTree(operation.getPayload());
    JsonNode resourceId = payload.get("poolResourceId");
    return resourceId != null && resourceId.isString() && !resourceId.asString().isBlank();
  }

  private void notifyPoolLateResult(
      OperationEntity operation, boolean succeeded, String resultJson) {
    JsonNode payload = objectMapper.readTree(operation.getPayload());
    JsonNode resourceId = payload.get("poolResourceId");
    JsonNode attempt = payload.get("poolAttempt");
    if (resourceId == null
        || !resourceId.isString()
        || resourceId.asString().isBlank()
        || attempt == null
        || !attempt.isNumber()) {
      log.warn(
          "[agent-operation] pooled late result missing resource identity, operationId={},"
              + " agentId={}",
          operation.getId(),
          operation.getAgentId());
      return;
    }
    PoolLateResultHandler facade = poolFacade.getIfAvailable();
    if (facade == null) {
      log.warn(
          "[agent-operation] pooled late result has no PoolFacade, operationId={}, agentId={}",
          operation.getId(),
          operation.getAgentId());
      return;
    }
    try {
      facade.onLatePrepareResult(resourceId.asString(), attempt.asLong(), succeeded, resultJson);
    } catch (RuntimeException e) {
      log.warn(
          "[agent-operation] pooled late result write-back failed, operationId={}, resourceId={},"
              + " attempt={}, error={}",
          operation.getId(),
          resourceId.asString(),
          attempt.asLong(),
          e.getClass().getSimpleName());
    }
  }

  private String logContextValue(String payloadJson, String field) {
    JsonNode value = objectMapper.readTree(payloadJson).get(field);
    return value == null || !value.isString() ? null : value.asString();
  }

  private String poolActionOf(String payloadJson) {
    JsonNode value = objectMapper.readTree(payloadJson).get("poolAction");
    if (value == null || !value.isString() || value.asString().isBlank()) {
      return "none";
    }
    try {
      return PoolAction.valueOf(value.asString()).name();
    } catch (IllegalArgumentException e) {
      return "none";
    }
  }

  private boolean hasSnapshotRef(String payloadJson) {
    JsonNode snapshotRef = objectMapper.readTree(payloadJson).get("snapshotRef");
    return snapshotRef != null && !snapshotRef.isNull();
  }

  private JsonNode requiredField(JsonNode parent, String field, String context) {
    JsonNode value = parent == null ? null : parent.get(field);
    if (value == null || value.isNull()) {
      throw malformedResult(context + " missing " + field);
    }
    return value;
  }

  private InternalErrorException malformedResult(String detail) {
    return new InternalErrorException(KailashErrorCode.INTERNAL_ERROR, detail);
  }

  private static OperationType parseOperationType(String op) {

    if (op == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "unknown agent operation: null");
    }
    try {
      return OperationType.valueOf(op.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException exception) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "unknown agent operation: " + op, exception);
    }
  }

  private static ServiceUnavailableException timeoutException(
      String operationId, OperationType op, Duration timeout, Throwable cause) {
    String message =
        "agent operation did not finish before timeout, operationId="
            + operationId
            + ", op="
            + op
            + ", timeout="
            + timeout;
    return cause == null
        ? new ServiceUnavailableException(AgentErrorCode.AGENT_OPERATION_TIMEOUT, message)
        : new ServiceUnavailableException(AgentErrorCode.AGENT_OPERATION_TIMEOUT, message, cause);
  }
}
