/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class RemoteAgentDispatcher implements SlotDriver {

  private static final String STATIC_METADATA_UNAVAILABLE =
      "static metadata not available on dispatcher; read from instance registry";

  private static final String RESTORE_STEP_SHELL = "shell";

  private static final String RESTORE_STEP_SEED = "seed";

  private final String agentId;
  private final AgentOperationService operations;
  private final ObjectMapper mapper;

  public RemoteAgentDispatcher(
      String agentId, AgentOperationService operations, ObjectMapper mapper) {
    this.agentId = agentId;
    this.operations = operations;
    this.mapper = mapper;
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.ACQUIRE),
            req.slotId(),
            agentId,
            instanceName(req),
            shellPayload(req).toString());
    return readResult(resultJson, AcquireResult.class);
  }

  @Override
  public boolean performsInlineSeedProvision() {
    return false;
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    ObjectNode node = shellPayload(req);
    node.put("snapshotRef", snapshotRef);
    if (payload != null) {
      node.set("seed", mapper.valueToTree(payload));
    }
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.ACQUIRE), req.slotId(), agentId, instanceName(req), node.toString());
    return readResult(resultJson, AcquireResult.class);
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    ObjectNode node = mapper.createObjectNode();
    node.put("category", req.instance().category());
    node.put("resourceName", req.resourceName());
    putTenantId(node, req.tenantId());
    putSlotCredentials(node, req.slotCredentials());
    putConnection(node, req.connection());
    putLogContext(node, req.requestId(), req.operationId(), req.agentId());
    putSeedPoolIdentity(node, req);
    if (payload != null) {
      node.set("seed", mapper.valueToTree(payload));
    }
    operations.executeAndAwait(
        op(OperationType.PROVISION), req.slotId(), agentId, instanceName(req), node.toString());
  }

  @Override
  public AcquireResult deprovisionPool(ShellRequest req) {
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.DEPROVISION),
            req.slotId(),
            agentId,
            instanceName(req),
            shellPayload(req).toString());
    return resultJson == null || resultJson.isBlank()
        ? null
        : readResult(resultJson, AcquireResult.class);
  }

  @Override
  public void deprovision(ShellRequest req) {
    if (req.poolAction() == PoolAction.RECYCLE || req.poolAction() == PoolAction.DISCARD) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "remote pooled "
              + req.poolAction()
              + " must use deprovisionPool, resourceId="
              + req.poolResourceId());
    }
    operations.executeAndAwait(
        op(OperationType.DEPROVISION),
        req.slotId(),
        agentId,
        instanceName(req),
        shellPayload(req).toString());
  }

  @Override
  public String snapshot(ShellRequest req) {
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.SNAPSHOT),
            req.slotId(),
            agentId,
            instanceName(req),
            shellPayload(req).toString());
    JsonNode ref = mapper.readTree(resultJson).get("snapshotRef");
    if (ref == null || !ref.isString()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "agent SNAPSHOT result missing string snapshotRef, slotId=" + req.slotId());
    }
    return ref.asString();
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    ObjectNode node = shellPayload(req);
    node.put("snapshotRef", snapshotRef);
    node.put("step", RESTORE_STEP_SHELL);
    operations.executeAndAwait(
        op(OperationType.RESTORE), req.slotId(), agentId, instanceName(req), node.toString());
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    requireNoPoolIdentity(req);
    ObjectNode node = mapper.createObjectNode();
    node.put("category", req.instance().category());
    node.put("resourceName", req.resourceName());
    putTenantId(node, req.tenantId());
    putSlotCredentials(node, req.slotCredentials());
    putConnection(node, req.connection());
    putLogContext(node, req.requestId(), req.operationId(), req.agentId());
    node.put("snapshotRef", snapshotRef);
    node.put("step", RESTORE_STEP_SEED);
    operations.executeAndAwait(
        op(OperationType.RESTORE), req.slotId(), agentId, instanceName(req), node.toString());
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.PROBE_HEALTH),
            slot.slotId(),
            agentId,
            instanceNameOf(slot),
            slotPayload(slot).toString());
    return readResult(resultJson, ProbeResult.HealthProbe.class);
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    ObjectNode node = shellPayloadBase(req);
    node.put("page", page);
    node.put("size", size);
    if (query != null) {
      node.put("query", query);
    }
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.PROBE_LOGS),
            req.slotId(),
            agentId,
            instanceName(req),
            node.toString());
    return readResult(resultJson, ProbeResult.LogsProbe.class);
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.PROBE_STATS),
            slot.slotId(),
            agentId,
            instanceNameOf(slot),
            slotPayload(slot).toString());
    return readResult(resultJson, ProbeResult.StatsProbe.class);
  }

  @Override
  public ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    ObjectNode node = mapper.createObjectNode();
    node.put("category", instance.category());
    node.set("slots", mapper.valueToTree(slots));
    String resultJson =
        operations.executeAndAwait(
            op(OperationType.RECONCILE),
            instance.name(),
            agentId,
            instance.name(),
            node.toString());
    return readResult(resultJson, ReconcileResult.class);
  }

  @Override
  public String categoryId() {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public List<String> supportedVersions() {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public boolean requiresInstances() {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public boolean requiresAdminCredentials() {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public int maxCapacity() {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }

  private ObjectNode shellPayload(ShellRequest req) {
    ObjectNode node = shellPayloadBase(req);
    putTenantId(node, req.tenantId());
    putLogContext(node, req.requestId(), req.operationId(), req.agentId());
    return node;
  }

  private ObjectNode shellPayloadBase(ShellRequest req) {
    ObjectNode node = mapper.createObjectNode();
    node.put("category", req.instance().category());
    if (req.consumerSpec() != null) {
      node.set("spec", mapper.valueToTree(req.consumerSpec()));
    }
    node.put("resourceName", req.resourceName());
    putLongIfPresent(node, "credentialGroupId", req.credentialGroupId());
    putTextIfPresent(node, "slotUsername", req.slotUsername());
    putPoolPayload(node, req);
    return node;
  }

  private static void putPoolPayload(ObjectNode node, ShellRequest req) {
    putTextIfPresent(node, "poolAction", req.poolAction() == null ? null : req.poolAction().name());
    putTextIfPresent(node, "poolResourceId", req.poolResourceId());
    putLongIfPresent(node, "poolGeneration", req.poolGeneration());
    putLongIfPresent(node, "poolAttempt", req.poolAttempt());
    putTextIfPresent(node, "poolNextSchema", req.poolNextSchema());
    putTextIfPresent(node, "poolNextRole", req.poolNextRole());
    putTextIfPresent(node, "poolNextPassword", req.poolNextPassword());
    putTextIfPresent(node, "poolPrepareEndpoint", req.poolPrepareEndpoint());
    putTextIfPresent(node, "poolPreparePoolEndpoint", req.poolPreparePoolEndpoint());
    node.put("poolWorker", Boolean.TRUE.equals(req.poolWorker()));
  }

  private static void putTextIfPresent(ObjectNode node, String key, String value) {
    if (value != null) {
      node.put(key, value);
    }
  }

  private static void putLongIfPresent(ObjectNode node, String key, Long value) {
    if (value == null) {
      node.putNull(key);
    } else {
      node.put(key, value);
    }
  }

  private static void putLogContext(
      ObjectNode node, String requestId, String operationId, String agentId) {
    if (requestId != null) {
      node.put("requestId", requestId);
    }
    if (operationId != null) {
      node.put("operationId", operationId);
    }
    if (agentId != null) {
      node.put("agentId", agentId);
    }
  }

  private static void requireNoPoolIdentity(SeedRequest req) {
    if (req.poolResourceId() != null || req.poolGeneration() != null || req.poolAttempt() != null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "RESTORE(seed) does not support pool identity fields");
    }
  }

  private static void putSeedPoolIdentity(ObjectNode node, SeedRequest req) {
    if (req.poolResourceId() == null) {
      return;
    }
    node.put("poolResourceId", req.poolResourceId());
    if (req.poolGeneration() != null) {
      node.put("poolGeneration", req.poolGeneration());
    }
    if (req.poolAttempt() != null) {
      node.put("poolAttempt", req.poolAttempt());
    }
  }

  private static void putTenantId(ObjectNode node, String tenantId) {
    if (tenantId == null) {
      node.putNull("tenantId");
    } else {
      node.put("tenantId", tenantId);
    }
  }

  private ObjectNode slotPayload(Slot slot) {
    ObjectNode node = mapper.createObjectNode();
    node.put("category", slot.category());
    if (slot.resourceName() != null) {
      node.put("resourceName", slot.resourceName());
    }
    putSlotCredentials(node, slot.credentials());

    putConnection(node, slot.connection());
    node.put("status", slot.status().name());
    return node;
  }

  private static void putSlotCredentials(ObjectNode node, SlotCredentials credentials) {
    if (credentials == null) {
      return;
    }
    if (credentials.username() != null) {
      node.put("slotUsername", credentials.username());
    }
    if (credentials.password() != null) {
      node.put("slotPassword", credentials.password());
    } else if (credentials.token() != null) {
      node.put("slotToken", credentials.token());
    }
  }

  private void putConnection(ObjectNode node, ResourceConnection connection) {
    if (connection == null) {
      return;
    }
    node.set(
        "connection",
        mapper.readTree(mapper.writerFor(ResourceConnection.class).writeValueAsString(connection)));
  }

  private static String op(OperationType operationType) {
    return operationType.name();
  }

  private static String instanceName(ShellRequest req) {
    return req.instance().name();
  }

  private static String instanceName(SeedRequest req) {
    return req.instance().name();
  }

  private static String instanceNameOf(Slot slot) {
    if (slot.instance() == null || slot.instance().name() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "remote dispatcher cannot address a slot without an instance descriptor: "
              + slot.slotId()
              + " (instanceless categories must reach their driver directly)");
    }
    return slot.instance().name();
  }

  private <T> T readResult(String resultJson, Class<T> type) {
    return mapper.readValue(resultJson, type);
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }
}
