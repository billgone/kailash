/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.ijsonrpc.JsonRpcMethodHandler;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.sdk.driver.AcquireCleanupFailure;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
public class AgentOperationExecutor {

  static final String METHOD_ACQUIRE = "slot.acquire";

  static final String METHOD_PROVISION = "slot.provision";
  static final String METHOD_DEPROVISION = "slot.deprovision";
  static final String METHOD_SNAPSHOT = "slot.snapshot";
  static final String METHOD_RESTORE = "slot.restore";
  static final String METHOD_PROBE_HEALTH = "slot.probe_health";
  static final String METHOD_PROBE_LOGS = "slot.probe_logs";
  static final String METHOD_PROBE_STATS = "slot.probe_stats";
  static final String METHOD_RECONCILE = "slot.reconcile";

  static final String METHOD_RECONCILE_OPS = "agent.reconcileOps";

  private static final String OP_ACQUIRE = "ACQUIRE";
  private static final String OP_PROVISION = "PROVISION";
  private static final String OP_DEPROVISION = "DEPROVISION";
  private static final String OP_SNAPSHOT = "SNAPSHOT";
  private static final String OP_RESTORE = "RESTORE";
  private static final String OP_PROBE_HEALTH = "PROBE_HEALTH";
  private static final String OP_PROBE_LOGS = "PROBE_LOGS";
  private static final String OP_PROBE_STATS = "PROBE_STATS";
  private static final String OP_RECONCILE = "RECONCILE";

  private static final String STATUS_SUCCEEDED = "SUCCEEDED";
  private static final String STATUS_FAILED = "FAILED";

  private static final String RESTORE_STEP_SHELL = "shell";

  private static final String RESTORE_STEP_SEED = "seed";

  private static final int RPC_APP_ERROR_CODE = -32_000;

  private static final int RESULT_ENVELOPE_SLACK_BYTES = 1024;

  private final LocalAgentInstanceCatalog catalog;
  private final AgentKernel kernel;
  private final AgentSpecModules specModules;
  private final SnapshotStore snapshotStore;
  private final ObjectMapper mapper;
  private final AgentStripeExecutor stripes;

  private final int maxMessageBytes;

  private final Map<String, UnconfirmedEntry> unconfirmed = new ConcurrentHashMap<>();

  private final Set<String> received = ConcurrentHashMap.newKeySet();

  private final Map<String, Integer> inflightReported = new ConcurrentHashMap<>();

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile Consumer<List<AgentMessages.OpReport>> resultsSink;

  public AgentOperationExecutor(
      LocalAgentInstanceCatalog catalog,
      AgentKernel kernel,
      AgentSpecModules specModules,
      SnapshotStore snapshotStore,
      ObjectMapper mapper,
      AgentStripeExecutor stripes,
      int maxMessageBytes) {
    this.catalog = catalog;
    this.kernel = kernel;
    this.specModules = specModules;
    this.snapshotStore = snapshotStore;
    this.mapper = mapper;
    this.stripes = stripes;
    this.maxMessageBytes = maxMessageBytes;
  }

  public void registerSlotHandlers(JsonRpcDispatcher dispatcher) {
    dispatcher.register(METHOD_ACQUIRE, handlerOf(OP_ACQUIRE));
    dispatcher.register(METHOD_PROVISION, handlerOf(OP_PROVISION));
    dispatcher.register(METHOD_DEPROVISION, handlerOf(OP_DEPROVISION));
    dispatcher.register(METHOD_SNAPSHOT, handlerOf(OP_SNAPSHOT));
    dispatcher.register(METHOD_RESTORE, handlerOf(OP_RESTORE));
    dispatcher.register(METHOD_PROBE_HEALTH, directHandlerOf(OP_PROBE_HEALTH));
    dispatcher.register(METHOD_PROBE_LOGS, directHandlerOf(OP_PROBE_LOGS));
    dispatcher.register(METHOD_PROBE_STATS, directHandlerOf(OP_PROBE_STATS));

    dispatcher.register(METHOD_RECONCILE, directHandlerOf(OP_RECONCILE));
  }

  public void registerReconcileHandler(JsonRpcDispatcher dispatcher) {
    dispatcher.register(METHOD_RECONCILE_OPS, this::handleReconcileOps);
  }

  private List<AgentMessages.OpReport> handleReconcileOps(JsonRpcRequest request) {
    if (!(request.params() instanceof List<?> ids)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "agent.reconcileOps params must be an array of operation ids, got: "
              + (request.params() == null ? "null" : request.params().getClass().getSimpleName()));
    }
    List<AgentMessages.OpReport> reports = new ArrayList<>(ids.size());
    for (Object id : ids) {
      if (!(id instanceof String operationId) || operationId.isBlank()) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "agent.reconcileOps params entries must be non-blank strings, method="
                + request.method());
      }
      reports.add(reconcileReportOf(operationId));
    }
    log.info(
        "[kailash-agent] reconcile answered, asked={}, reports={}", ids.size(), reports.size());
    return reports;
  }

  private AgentMessages.OpReport reconcileReportOf(String operationId) {
    inflightReported.merge(operationId, 1, Integer::sum);
    ReconcileReport report = reconcileReport(operationId);
    return switch (report.state()) {
      case COMPLETED -> {
        clearInflightRegistration(operationId);
        AgentMessages.ResultRequest outcome = report.outcome();
        yield new AgentMessages.OpReport(
            operationId, "completed", outcome.status(), reconciledResultOf(outcome));
      }
      case INFLIGHT -> new AgentMessages.OpReport(operationId, "inflight", null, null);
      case NOT_RECEIVED -> {
        clearInflightRegistration(operationId);
        yield new AgentMessages.OpReport(operationId, "notReceived", null, null);
      }
    };
  }

  private void clearInflightRegistration(String operationId) {
    inflightReported.computeIfPresent(
        operationId, (id, registrations) -> registrations <= 1 ? null : registrations - 1);
  }

  public List<AgentMessages.OpReport> drainCompletedReports() {
    List<AgentMessages.OpReport> reports = new ArrayList<>(unconfirmed.size());
    unconfirmed.forEach(
        (operationId, entry) ->
            reports.add(
                new AgentMessages.OpReport(
                    operationId,
                    "completed",
                    entry.result().status(),
                    reconciledResultOf(entry.result()))));
    return reports;
  }

  public void resultsSink(Consumer<List<AgentMessages.OpReport>> sink) {
    this.resultsSink = sink;
  }

  private String reconciledResultOf(AgentMessages.ResultRequest outcome) {
    if (STATUS_SUCCEEDED.equals(outcome.status()) || outcome.result() == null) {
      return outcome.result();
    }
    ObjectNode wrapped = mapper.createObjectNode();
    wrapped.set("error", mapper.readTree(outcome.result()));
    return mapper.writeValueAsString(wrapped);
  }

  private JsonRpcMethodHandler handlerOf(String op) {
    return request -> dispatchToStripe(op, request);
  }

  private JsonRpcMethodHandler directHandlerOf(String op) {
    return request -> dispatchDirectly(op, request);
  }

  private Object malformedInstructionResponse(JsonRpcRequest request, Exception e) {
    RemoteErrors.ErrorPayload error = RemoteErrors.fromException(e);
    log.warn(
        "[kailash-agent] reject malformed instruction, method={}, id={}, httpStatus={}, message={}",
        request.method(),
        request.id(),
        error.httpStatus(),
        error.message(),
        e);
    return toRpcResponse(
        request.id(),
        new AgentMessages.ResultRequest(STATUS_FAILED, mapper.writeValueAsString(error)));
  }

  private AgentMessages.ResultRequest executeSafely(AgentMessages.OperationView operation) {
    try {
      AgentMessages.ResultRequest outcome = executeAndReport(operation);
      if (STATUS_SUCCEEDED.equals(outcome.status())) {
        log.info(
            "[kailash-agent] operation operationId={} succeeded, requestId={}, agentId={}",
            operation.id(),
            logContextValue(operation.payload(), "requestId"),
            logContextValue(operation.payload(), "agentId"));
      }
      return outcome;
    } catch (Exception e) {
      log.error(
          "[kailash-agent] operation operationId={} escaped execution guard, converting to FAILED,"
              + " requestId={}, agentId={}",
          operation.id(),
          logContextValue(operation.payload(), "requestId"),
          logContextValue(operation.payload(), "agentId"),
          e);
      RemoteErrors.ErrorPayload error = RemoteErrors.fromException(e);
      return new AgentMessages.ResultRequest(STATUS_FAILED, mapper.writeValueAsString(error));
    }
  }

  private AgentMessages.ResultRequest compactOversizedOutcome(
      AgentMessages.OperationView operation, AgentMessages.ResultRequest outcome) {
    String reconciled = reconciledResultOf(outcome);

    if (reconciled == null) {
      if (RESULT_ENVELOPE_SLACK_BYTES <= maxMessageBytes) {
        return outcome;
      }
    } else if (isAscii(reconciled)) {
      long approximateBytes = escapedUtf8Length(reconciled) + RESULT_ENVELOPE_SLACK_BYTES;
      if (approximateBytes <= maxMessageBytes) {
        return outcome;
      }
    }
    AgentMessages.OpReport report =
        new AgentMessages.OpReport(operation.id(), "completed", outcome.status(), reconciled);
    long bytes =
        JsonRpcMessageLimits.utf8Length(
            mapper.writeValueAsString(JsonRpcRequest.notify("agent.results", List.of(report))));
    if (bytes <= maxMessageBytes) {
      return outcome;
    }
    log.warn(
        "[kailash-agent] operation {} result too large for reconciliation, bytes={}, limit={},"
            + " returning compact FAILED",
        operation.id(),
        bytes,
        maxMessageBytes);
    RemoteErrors.ErrorPayload error =
        new RemoteErrors.ErrorPayload(
            AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.httpStatus(),
            AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.messageKey(),
            "agent result too large for reconciliation",
            new Object[] {bytes, maxMessageBytes, operation.op()},
            null);
    return new AgentMessages.ResultRequest(STATUS_FAILED, mapper.writeValueAsString(error));
  }

  static long escapedUtf8Length(String value) {
    long bytes = 0;
    int index = 0;
    while (index < value.length()) {
      char c = value.charAt(index);
      if (c == '"' || c == '\\' || c == '\b' || c == '\t' || c == '\n' || c == '\f' || c == '\r') {
        bytes += 2;
      } else if (c < 0x20) {
        bytes += 6;
      } else if (c < 0x80) {
        bytes += 1;
      } else if (Character.isHighSurrogate(c)
          && index + 1 < value.length()
          && Character.isLowSurrogate(value.charAt(index + 1))) {
        bytes += 4;
        index++;
      } else if (Character.isHighSurrogate(c) || Character.isLowSurrogate(c)) {
        bytes += 6;
      } else if (c < 0x800) {
        bytes += 2;
      } else {
        bytes += 3;
      }
      index++;
    }
    return bytes;
  }

  private static boolean isAscii(String value) {
    for (int index = 0; index < value.length(); index++) {
      if (value.charAt(index) >= 0x80) {
        return false;
      }
    }
    return true;
  }

  Object dispatchToStripe(String op, JsonRpcRequest request) {
    AgentMessages.OperationView operation;
    try {
      operation = toOperation(op, request);
    } catch (Exception e) {
      return malformedInstructionResponse(request, e);
    }
    log.info(
        "[kailash-agent] received operation operationId={}, op={}, slotId={}, instance={},"
            + " requestId={}, agentId={}",
        operation.id(),
        operation.op(),
        operation.slotId(),
        operation.instanceName(),
        logContextValue(operation.payload(), "requestId"),
        logContextValue(operation.payload(), "agentId"));
    received.add(operation.id());
    String lockKey = operation.slotId();
    try {
      String poolResourceId =
          PoolInstructionRules.poolResourceId(mapper.readTree(operation.payload()));
      if (poolResourceId != null) {
        lockKey = poolResourceId;
      }
      return stripes.execute(
          lockKey,
          logContextValue(operation.payload(), "requestId"),
          operation.id(),
          logContextValue(operation.payload(), "agentId"),
          () -> {
            AgentMessages.ResultRequest outcome = executeSafely(operation);
            recordCompleted(operation.id(), outcome);
            reportCompletionIfAsked(operation.id(), outcome);
            return toRpcResponse(request.id(), outcome);
          });
    } catch (RuntimeException e) {

      received.remove(operation.id());
      RemoteErrors.ErrorPayload error = RemoteErrors.fromException(e);
      log.warn(
          "[kailash-agent] operation operationId={} could not take the slot lock, requestId={},"
              + " agentId={}, httpStatus={}, message={}",
          operation.id(),
          logContextValue(operation.payload(), "requestId"),
          logContextValue(operation.payload(), "agentId"),
          error.httpStatus(),
          error.message(),
          e);
      return toRpcResponse(
          request.id(),
          new AgentMessages.ResultRequest(STATUS_FAILED, mapper.writeValueAsString(error)));
    }
  }

  Object dispatchDirectly(String op, JsonRpcRequest request) {
    AgentMessages.OperationView operation;
    try {
      operation = toOperation(op, request);
    } catch (Exception e) {
      return malformedInstructionResponse(request, e);
    }
    log.info(
        "[kailash-agent] received probe operation id={}, op={}, slotId={}, instance={}",
        operation.id(),
        operation.op(),
        operation.slotId(),
        operation.instanceName());
    received.add(operation.id());
    AgentMessages.ResultRequest outcome = executeSafely(operation);
    recordCompleted(operation.id(), outcome);
    reportCompletionIfAsked(operation.id(), outcome);
    return toRpcResponse(request.id(), outcome);
  }

  private void recordCompleted(String operationId, AgentMessages.ResultRequest outcome) {
    unconfirmed.put(operationId, new UnconfirmedEntry(outcome));
    received.remove(operationId);
  }

  private void reportCompletionIfAsked(String operationId, AgentMessages.ResultRequest outcome) {
    if (inflightReported.remove(operationId) == null) {
      return;
    }
    Consumer<List<AgentMessages.OpReport>> sink = resultsSink;
    if (sink == null) {
      return;
    }
    try {
      sink.accept(
          List.of(
              new AgentMessages.OpReport(
                  operationId, "completed", outcome.status(), reconciledResultOf(outcome))));
      log.info(
          "[kailash-agent] operation {} result reported via agent.results (registered during"
              + " reconcile)",
          operationId);
    } catch (Exception e) {
      log.warn(
          "[kailash-agent] agent.results send failed for operation {}, will re-report on next"
              + " reconnect",
          operationId,
          e);
    }
  }

  private Object toRpcResponse(long requestId, AgentMessages.ResultRequest outcome) {
    try {
      if (STATUS_SUCCEEDED.equals(outcome.status())) {
        return outcome.result() == null ? null : mapper.readTree(outcome.result());
      }
      JsonNode errorData = mapper.readTree(outcome.result());
      String messageKey = errorData.path("messageKey").asString(null);
      return JsonRpcResponse.failure(
          requestId,
          new JsonRpcError(
              RPC_APP_ERROR_CODE,
              messageKey == null ? "agent operation failed" : messageKey,
              errorData));
    } catch (Exception e) {
      log.error(
          "[kailash-agent] operation result encoding failed, answering internal error, status={}",
          outcome.status(),
          e);
      return JsonRpcResponse.failure(
          requestId, JsonRpcError.internalError("agent result encoding failed"));
    }
  }

  public void handleAck(String operationId) {
    UnconfirmedEntry removed = unconfirmed.remove(operationId);
    if (removed != null && log.isDebugEnabled()) {
      log.debug(
          "[kailash-agent] operation {} acked by control plane, status={}",
          operationId,
          removed.result().status());
    }
  }

  public boolean busy() {
    return stripes.inflight() > 0;
  }

  public ReconcileReport reconcileReport(String operationId) {
    if (received.contains(operationId)) {
      return new ReconcileReport(ReconcileState.INFLIGHT, null);
    }
    UnconfirmedEntry entry = unconfirmed.get(operationId);
    if (entry != null) {
      return new ReconcileReport(ReconcileState.COMPLETED, entry.result());
    }
    return new ReconcileReport(ReconcileState.NOT_RECEIVED, null);
  }

  public record ReconcileReport(ReconcileState state, AgentMessages.ResultRequest outcome) {}

  private record UnconfirmedEntry(AgentMessages.ResultRequest result) {}

  private record ExecutionResult(
      String result, ShellRequest acquireCleanup, AcquireResult acquireResult) {

    static ExecutionResult withoutAcquireCleanup(String result) {
      return new ExecutionResult(result, null, null);
    }
  }

  private static final class AcquireResultAssemblyFailure extends InternalErrorException {
    private static final long serialVersionUID = 1L;

    private final RuntimeException original;
    private final transient AcquireResult acquireResult;

    private AcquireResultAssemblyFailure(RuntimeException original, AcquireResult acquireResult) {
      super(SystemErrorCode.ILLEGAL_STATE, original);
      this.original = original;
      this.acquireResult = acquireResult;
    }
  }

  public enum ReconcileState {
    COMPLETED,
    INFLIGHT,
    NOT_RECEIVED
  }

  private AgentMessages.OperationView toOperation(String op, JsonRpcRequest request) {
    if (!(request.params() instanceof Map<?, ?> params)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "instruction params must be a JSON object, method=" + request.method());
    }
    String operationId = requiredText(params.get("operationId"), "operationId", request, null);
    String instanceName = requiredText(params.get("instanceName"), "instanceName", request, null);
    Object payloadRaw = params.get("payload");
    String payload;
    if (payloadRaw instanceof String s) {
      payload = s;
    } else if (payloadRaw != null) {
      payload = mapper.writeValueAsString(payloadRaw);
    } else {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "instruction params is missing required field [payload], method=" + request.method());
    }
    JsonNode payloadNode = mapper.readTree(payload);
    String poolResourceId = PoolInstructionRules.poolResourceId(payloadNode);
    String slotId = requiredText(params.get("slotId"), "slotId", request, poolResourceId);
    return new AgentMessages.OperationView(operationId, slotId, op, instanceName, payload);
  }

  private static String requiredText(
      Object raw, String field, JsonRpcRequest request, String poolResourceId) {
    if ("slotId".equals(field) && poolResourceId != null && raw == null) {
      return poolResourceId;
    }
    if (raw instanceof String s && !s.isBlank()) {
      return s;
    }
    throw new BadRequestException(
        KailashErrorCode.INVALID_ARGUMENT,
        "instruction params is missing required string field ["
            + field
            + "], method="
            + request.method());
  }

  private AgentMessages.ResultRequest executeAndReport(AgentMessages.OperationView operation) {
    ExecutionResult execution = null;
    try {
      execution = execute(operation);
      String resultJson = withPoolIdentity(execution.result(), operation.payload());
      AgentMessages.ResultRequest outcome =
          compactOversizedOutcome(
              operation, new AgentMessages.ResultRequest(STATUS_SUCCEEDED, resultJson));
      if (execution.acquireCleanup() != null
          && STATUS_FAILED.equals(outcome.status())
          && !deprovisionAfterAcquireFailure(execution.acquireCleanup(), "result-too-large")) {
        outcome =
            new AgentMessages.ResultRequest(
                STATUS_FAILED, withAcquireRecovery(outcome.result(), execution.acquireResult()));
      }
      return outcome;
    } catch (Exception e) {
      Exception failure = e;
      AcquireResult recovery = acquireRecoveryOf(e);
      if (e instanceof AcquireResultAssemblyFailure assemblyFailure) {
        recovery = assemblyFailure.acquireResult;
        failure = assemblyFailure.original;
      }
      if (execution != null
          && execution.acquireCleanup() != null
          && !deprovisionAfterAcquireFailure(
              execution.acquireCleanup(), "outcome-assembly-failed", failure)) {
        recovery = execution.acquireResult;
      }
      RemoteErrors.ErrorPayload error = RemoteErrors.fromException(failure);
      log.warn(
          "[kailash-agent] operation operationId={} failed, requestId={}, agentId={}, httpStatus={},"
              + " messageKey={}, message={}",
          operation.id(),
          logContextValue(operation.payload(), "requestId"),
          logContextValue(operation.payload(), "agentId"),
          error.httpStatus(),
          error.messageKey(),
          error.message(),
          failure);
      String result = mapper.writeValueAsString(error);
      if (recovery != null) {
        result = withAcquireRecovery(result, recovery);
      }
      return new AgentMessages.ResultRequest(STATUS_FAILED, result);
    }
  }

  private String withAcquireRecovery(String errorJson, AcquireResult acquireResult) {
    ObjectNode error = (ObjectNode) mapper.readTree(errorJson);
    ObjectNode recovery = error.putObject("acquireRecovery");
    recovery.put("resourceName", acquireResult.resourceName());
    if (acquireResult.credentials() == null) {
      recovery.putNull("credentials");
    } else {
      ObjectNode credentials = recovery.putObject("credentials");
      credentials.put("username", acquireResult.credentials().username());
      credentials.put("password", acquireResult.credentials().password());
      credentials.put("token", acquireResult.credentials().token());
    }
    return mapper.writeValueAsString(error);
  }

  private static AcquireResult acquireRecoveryOf(Throwable failure) {
    for (Throwable suppressed : failure.getSuppressed()) {
      if (suppressed instanceof AcquireCleanupFailure cleanupFailure) {
        return cleanupFailure.acquireResult();
      }
    }
    return null;
  }

  private String withPoolIdentity(String resultJson, String payloadJson) {
    JsonNode payload = mapper.readTree(payloadJson);
    String resourceId = PoolInstructionRules.poolResourceId(payload);
    if (resourceId == null) {
      return resultJson;
    }
    ObjectNode result =
        resultJson == null ? mapper.createObjectNode() : (ObjectNode) mapper.readTree(resultJson);
    result.put("poolResourceId", resourceId);
    Long generation = poolLongOrNull(payload, "poolGeneration");
    Long attempt = poolLongOrNull(payload, "poolAttempt");
    if (generation == null) {
      result.putNull("poolGeneration");
    } else {
      result.put("poolGeneration", generation.longValue());
    }
    if (attempt == null) {
      result.putNull("poolAttempt");
    } else {
      result.put("poolAttempt", attempt.longValue());
    }
    return mapper.writeValueAsString(result);
  }

  private void acceptPoolAttempt(AgentMessages.OperationView operation) {
    JsonNode payload = mapper.readTree(operation.payload());
    String resourceId = PoolInstructionRules.poolResourceId(payload);
    try {
      PoolInstructionRules.acceptSequence(
          stripes.poolSequences(),
          sequenceOperation(operation, payload),
          resourceId,
          poolLongOrNull(payload, "poolGeneration"),
          poolLongOrNull(payload, "poolAttempt"));
    } catch (BadRequestException e) {
      log.warn(
          "[kailash-agent] reject stale pool attempt, operationId={}, requestId={}, agentId={},"
              + " resourceId={}, generation={}, attempt={}, reason={}",
          operation.id(),
          logContextValue(operation.payload(), "requestId"),
          logContextValue(operation.payload(), "agentId"),
          resourceId,
          poolLongOrNull(payload, "poolGeneration"),
          poolLongOrNull(payload, "poolAttempt"),
          e.getMessage());
      throw e;
    }
  }

  private static String sequenceOperation(AgentMessages.OperationView operation, JsonNode payload) {
    String action = textOrNull(payload.get("poolAction"));
    return "DEPROVISION".equals(operation.op()) && action != null ? action : operation.op();
  }

  private static Long poolLongOrNull(JsonNode payload, String field) {
    JsonNode node = payload.get(field);
    return node == null || node.isNull() ? null : node.longValue();
  }

  private ExecutionResult execute(AgentMessages.OperationView operation) {
    JsonNode payload = mapper.readTree(operation.payload());
    String category = textOrThrow(payload, "category", operation);
    PoolInstructionRules.validate(operation.op(), operation.slotId(), payload);
    acceptPoolAttempt(operation);
    InstanceHandle instance = catalog.require(category, operation.instanceName());
    return switch (operation.op()) {
      case OP_ACQUIRE -> acquire(operation, payload, category, instance);
      case OP_PROVISION ->
          ExecutionResult.withoutAcquireCleanup(provision(operation, payload, category, instance));
      case OP_DEPROVISION -> {
        ShellRequest request = shellRequest(operation, payload, category, instance);
        AcquireResult poolResult =
            request.poolResourceId() == null ? null : kernel.deprovisionPool(request);
        if (request.poolResourceId() == null) {
          kernel.deprovision(request);
        }
        yield ExecutionResult.withoutAcquireCleanup(
            poolResult == null ? null : mapper.writeValueAsString(poolResult));
      }
      case OP_SNAPSHOT ->
          ExecutionResult.withoutAcquireCleanup(snapshot(operation, payload, category, instance));
      case OP_RESTORE -> {
        restore(operation, payload, category, instance);
        yield ExecutionResult.withoutAcquireCleanup(null);
      }
      case OP_PROBE_HEALTH ->
          ExecutionResult.withoutAcquireCleanup(
              mapper.writeValueAsString(
                  kernel.probeHealth(slotOf(operation, payload, category, instance))));
      case OP_PROBE_LOGS ->
          ExecutionResult.withoutAcquireCleanup(
              mapper.writeValueAsString(
                  kernel.probeLogs(
                      shellRequest(operation, payload, category, instance),
                      intOrThrow(payload, "page", operation),
                      intOrThrow(payload, "size", operation),
                      textOrNull(payload.get("query")))));
      case OP_PROBE_STATS ->
          ExecutionResult.withoutAcquireCleanup(
              mapper.writeValueAsString(
                  kernel.probeStats(slotOf(operation, payload, category, instance))));
      case OP_RECONCILE -> {

        JsonNode slotsNode = payload.get("slots");
        if (slotsNode == null || !slotsNode.isArray()) {
          throw new BadRequestException(
              KailashErrorCode.INVALID_ARGUMENT,
              "RECONCILE payload is missing slots array, instance=" + operation.instanceName());
        }
        List<Slot> reconcileSlots = List.of(mapper.treeToValue(slotsNode, Slot[].class));
        yield ExecutionResult.withoutAcquireCleanup(
            mapper.writeValueAsString(kernel.reconcile(instance, reconcileSlots)));
      }
      default ->
          throw new BadRequestException(
              KailashErrorCode.INVALID_ARGUMENT,
              "unknown operation ["
                  + operation.op()
                  + "] for slot "
                  + operation.slotId()
                  + " (control plane and agent version mismatch?)");
    };
  }

  private ExecutionResult acquire(
      AgentMessages.OperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    JsonNode specNode = payload.get("spec");
    if (specNode == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "ACQUIRE payload is missing spec, slotId=" + operation.slotId());
    }
    SlotSpec spec = mapper.treeToValue(specNode, SlotSpec.class);
    String snapshotRef = textOrNull(payload.get("snapshotRef"));
    ShellRequest request = shellRequestOf(operation, spec, payload, instance);
    log.info(
        "[kailash-agent] kernel acquire slotId={}, category={}, instance={}, snapshotRef={},"
            + " identity=admin",
        operation.slotId(),
        category,
        instance.name(),
        snapshotRef == null ? "-" : snapshotRef);
    AcquireResult out =
        snapshotRef != null
            ? kernel.acquireWithSnapshot(request, seedPayloadOf(payload), snapshotRef)
            : kernel.acquire(request);

    ShellRequest cleanupRequest =
        request.poolResourceId() == null
            ? SlotDrivers.shellRequestAfterAcquire(request, out)
            : null;
    try {
      return new ExecutionResult(mapper.writeValueAsString(out), cleanupRequest, out);
    } catch (RuntimeException failure) {
      if (cleanupRequest != null
          && !deprovisionAfterAcquireFailure(
              cleanupRequest, "result-serialization-failed", failure)) {
        throw new AcquireResultAssemblyFailure(failure, out);
      }
      throw failure;
    }
  }

  private String provision(
      AgentMessages.OperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    SeedPayload content = seedPayloadOf(payload);
    if (content == null) {
      log.info(
          "[kailash-agent] provision no-op slotId={} (empty content), identity=slot",
          operation.slotId());
      return null;
    }
    SeedRequest request =
        new SeedRequest(
            operation.slotId(),
            textOrThrow(payload, "resourceName", operation),
            slotCredentialsOf(payload),
            connectionOf(operation, payload),
            instance,
            textOrNull(payload.get("tenantId")),
            textOrNull(payload.get("poolResourceId")),
            poolLongOrNull(payload, "poolGeneration"),
            poolLongOrNull(payload, "poolAttempt"),
            textOrNull(payload.get("requestId")),
            operation.id(),
            textOrNull(payload.get("agentId")));
    log.info(
        "[kailash-agent] kernel provision slotId={}, category={}, resource={}, identity=slot",
        operation.slotId(),
        category,
        request.resourceName());
    kernel.provision(request, content);
    return null;
  }

  private String snapshot(
      AgentMessages.OperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    String ref = kernel.snapshot(shellRequest(operation, payload, category, instance));
    ObjectNode result = mapper.createObjectNode();
    result.put("snapshotRef", ref);
    try {
      result.put("sizeBytes", snapshotStore.size(ref));
    } catch (SnapshotStoreException e) {
      log.info(
          "[kailash-agent] snapshot size unavailable on local store, snapshotRef={},"
              + " sizeBytes omitted (control plane records NULL)",
          ref,
          e);
    }
    return mapper.writeValueAsString(result);
  }

  private void restore(
      AgentMessages.OperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    String snapshotRef = textOrThrow(payload, "snapshotRef", operation);
    String step = textOrThrow(payload, "step", operation);
    log.info(
        "[kailash-agent] kernel restore slotId={}, category={}, ref={}, step={}, identity={}",
        operation.slotId(),
        category,
        snapshotRef,
        step,
        RESTORE_STEP_SHELL.equals(step) ? "admin" : "slot");
    if (RESTORE_STEP_SHELL.equals(step)) {
      kernel.restoreSameNamespace(
          shellRequest(operation, payload, category, instance), snapshotRef);
      return;
    }
    if (RESTORE_STEP_SEED.equals(step)) {
      ShellRequest shellRequest = shellRequest(operation, payload, category, instance);
      kernel.restoreSameNamespace(
          new SeedRequest(
              operation.slotId(),
              shellRequest.resourceName(),
              slotCredentialsOf(payload),
              connectionOf(operation, payload),
              instance,
              shellRequest.tenantId(),
              textOrNull(payload.get("poolResourceId")),
              poolLongOrNull(payload, "poolGeneration"),
              poolLongOrNull(payload, "poolAttempt")),
          snapshotRef);
      return;
    }
    throw new BadRequestException(
        KailashErrorCode.INVALID_ARGUMENT,
        "operation RESTORE for slot "
            + operation.slotId()
            + " carries unknown step ["
            + step
            + "] (expected \"shell\" or \"seed\" - control plane and agent version mismatch?)");
  }

  private Slot slotOf(
      AgentMessages.OperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    InstanceDescriptor descriptor =
        new InstanceDescriptor(
            instance.name(),
            category,
            instance.version(),
            instance.endpoint(),
            instance.managementUrl(),
            true,
            0L,
            0,
            null,
            null,
            null);
    return new Slot(
        operation.slotId(),
        category,
        textOrNull(payload.get("resourceName")),
        connectionOrNull(payload),
        null,
        slotCredentialsOf(payload),
        SlotStatus.valueOf(textOrThrow(payload, "status", operation)),
        null,
        null,
        null,
        null,
        descriptor);
  }

  private ShellRequest shellRequest(
      AgentMessages.OperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    return shellRequestOf(operation, specOrNull(payload), payload, instance, category);
  }

  private ShellRequest shellRequestOf(
      AgentMessages.OperationView operation,
      SlotSpec spec,
      JsonNode payload,
      InstanceHandle instance) {
    return shellRequestOf(operation, spec, payload, instance, spec.category());
  }

  private ShellRequest shellRequestOf(
      AgentMessages.OperationView operation,
      SlotSpec spec,
      JsonNode payload,
      InstanceHandle instance,
      String category) {
    ShellSpec shellSpec =
        spec == null
            ? new ShellSpec(null, null, null, null, null, null)
            : specModuleOf(category).toShellSpec(spec);
    Long credentialGroupId = credentialGroupIdOf(payload, operation);
    String resourceName = textOrNull(payload.get("resourceName"));
    if (resourceName == null && PoolInstructionRules.poolResourceId(payload) == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "resourceName is required for non-pooled operation " + operation.op());
    }
    return new ShellRequest(
        operation.slotId(),
        resourceName,
        textOrNull(payload.get("slotUsername")),
        shellSpec,
        instance,
        spec,
        textOrNull(payload.get("tenantId")),
        credentialGroupId,
        poolActionOf(payload),
        textOrNull(payload.get("poolResourceId")),
        poolLongOrNull(payload, "poolGeneration"),
        poolLongOrNull(payload, "poolAttempt"),
        textOrNull(payload.get("poolNextSchema")),
        textOrNull(payload.get("poolNextRole")),
        textOrNull(payload.get("poolNextPassword")),
        textOrNull(payload.get("poolPrepareEndpoint")),
        textOrNull(payload.get("poolPreparePoolEndpoint")),
        textOrNull(payload.get("requestId")),
        operation.id(),
        textOrNull(payload.get("agentId")),
        poolWorkerOf(payload));
  }

  private static Boolean poolWorkerOf(JsonNode payload) {
    JsonNode node = payload.get("poolWorker");
    if (node == null || node.isNull()) {
      return false;
    }
    if (!node.isBoolean()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "operation payload poolWorker must be a boolean when present");
    }
    return node.asBoolean();
  }

  private static PoolAction poolActionOf(JsonNode payload) {
    JsonNode node = payload.get("poolAction");
    if (node == null || node.isNull()) {
      return null;
    }
    return PoolAction.valueOf(node.asString());
  }

  private static Long credentialGroupIdOf(JsonNode payload, AgentMessages.OperationView operation) {
    JsonNode node = payload.get("credentialGroupId");
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.canConvertToLong()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "operation payload for slot "
              + operation.slotId()
              + " has invalid credentialGroupId; expected a nullable integer");
    }
    return node.longValue();
  }

  private SlotSpec specOrNull(JsonNode payload) {
    JsonNode specNode = payload.get("spec");
    return specNode == null ? null : mapper.treeToValue(specNode, SlotSpec.class);
  }

  private SeedPayload seedPayloadOf(JsonNode payload) {
    JsonNode seedNode = payload.get("seed");
    return seedNode == null ? null : mapper.treeToValue(seedNode, SeedPayload.class);
  }

  private boolean deprovisionAfterAcquireFailure(ShellRequest cleanupRequest, String trigger) {
    try {
      kernel.deprovision(cleanupRequest);
      log.info(
          "[kailash-agent] acquire rollback deprovision succeeded, slotId={}, resource={},"
              + " trigger={}",
          cleanupRequest.slotId(),
          cleanupRequest.resourceName(),
          trigger);
      return true;
    } catch (RuntimeException cleanupFailure) {
      log.error(
          "[kailash-agent] acquire cleanup failed, slotId={}, resource={}",
          cleanupRequest.slotId(),
          cleanupRequest.resourceName(),
          cleanupFailure);
      return false;
    }
  }

  @SuppressWarnings("PMD.CompareObjectsWithEquals")
  private boolean deprovisionAfterAcquireFailure(
      ShellRequest cleanupRequest, String trigger, Throwable failure) {
    try {
      kernel.deprovision(cleanupRequest);
      log.info(
          "[kailash-agent] acquire rollback deprovision succeeded, slotId={}, resource={},"
              + " trigger={}",
          cleanupRequest.slotId(),
          cleanupRequest.resourceName(),
          trigger);
      return true;
    } catch (RuntimeException cleanupFailure) {
      log.error(
          "[kailash-agent] acquire cleanup failed, slotId={}, resource={}",
          cleanupRequest.slotId(),
          cleanupRequest.resourceName(),
          cleanupFailure);
      if (cleanupFailure != failure) {
        failure.addSuppressed(cleanupFailure);
      }
      return false;
    }
  }

  private ResourceConnection connectionOrNull(JsonNode payload) {
    JsonNode node = payload.get("connection");
    if (node == null || node.isNull()) {
      return null;
    }
    return mapper.treeToValue(node, ResourceConnection.class);
  }

  private ResourceConnection connectionOf(AgentMessages.OperationView operation, JsonNode payload) {
    JsonNode node = payload.get("connection");
    if (node == null || node.isNull()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "operation "
              + operation.op()
              + " for slot "
              + operation.slotId()
              + " cannot be executed: the instruction payload carries no connection"
              + " - the control plane must include the persisted slot connection for"
              + " seed-side operations (older control plane version?)");
    }
    return mapper.treeToValue(node, ResourceConnection.class);
  }

  private SpecModule specModuleOf(String category) {
    return specModules
        .byCategory(category)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    SystemErrorCode.ILLEGAL_STATE,
                    "no SpecModule registered for category: "
                        + category
                        + " (plugin sdk jar missing from agent classpath?)"));
  }

  private static SlotCredentials slotCredentialsOf(JsonNode payload) {
    String username = textOrNull(payload.get("slotUsername"));
    String password = textOrNull(payload.get("slotPassword"));
    String token = textOrNull(payload.get("slotToken"));
    if (password != null) {
      return new SlotCredentials(username, password, null);
    }
    if (token != null) {
      return new SlotCredentials(null, null, token);
    }
    return null;
  }

  private static String textOrThrow(
      JsonNode payload, String field, AgentMessages.OperationView operation) {
    JsonNode node = payload.get(field);
    if (node == null || !node.isString() || node.asString().isBlank()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "operation payload for slot "
              + operation.slotId()
              + " is missing required string field ["
              + field
              + "]");
    }
    return node.asString();
  }

  private static int intOrThrow(
      JsonNode payload, String field, AgentMessages.OperationView operation) {
    JsonNode node = payload.get(field);
    if (node == null || !node.canConvertToInt()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "operation payload for slot "
              + operation.slotId()
              + " is missing required integer field ["
              + field
              + "]");
    }
    return node.asInt();
  }

  private String logContextValue(String payloadJson, String field) {
    JsonNode value = mapper.readTree(payloadJson).get(field);
    return value == null || !value.isString() ? null : value.asString();
  }

  private static String textOrNull(JsonNode node) {
    return node == null || !node.isString() ? null : node.asString();
  }
}
