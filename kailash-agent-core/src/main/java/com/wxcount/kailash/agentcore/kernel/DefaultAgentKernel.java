/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.Collection;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
public class DefaultAgentKernel implements AgentKernel {

  private final AgentStripeExecutor stripes;
  private final AgentDriverRegistry registry;

  public DefaultAgentKernel(AgentStripeExecutor stripes, AgentDriverRegistry registry) {
    this.stripes = stripes;
    this.registry = registry;
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    return submitAndAwait("acquire", req, () -> withPoolIdentity(req, driverOf(req).acquire(req)));
  }

  private static AcquireResult withPoolIdentity(ShellRequest req, AcquireResult out) {
    if (req.poolResourceId() == null) {
      return out;
    }
    return new AcquireResult(
        out.credentials(),
        out.resourceName(),
        out.connection(),
        req.poolResourceId(),
        req.poolGeneration(),
        req.poolAttempt());
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return submitAndAwait(
        "acquireWithSnapshot",
        req,
        () -> driverOf(req).acquireWithSnapshot(req, payload, snapshotRef));
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    PoolInstructionRules.validate(req);
    String lockKey = req.poolResourceId() == null ? req.slotId() : req.poolResourceId();
    log.info(
        "[agent-kernel] submit operation=provision, slotId={}, requestId={}, operationId={},"
            + " agentId={}",
        lockKey,
        req.requestId(),
        req.operationId(),
        req.agentId());
    stripes.execute(
        lockKey,
        req.requestId(),
        req.operationId(),
        req.agentId(),
        () -> {
          acceptSequence(req, "PROVISION");
          return executeInStripe(
              "provision",
              lockKey,
              req,
              () -> {
                driverOf(req).provision(req, payload);
                return null;
              });
        });
  }

  @Override
  public void deprovision(ShellRequest req) {
    submitAndAwait(
        "deprovision",
        req,
        () -> {
          driverOf(req).deprovision(req);
          if (req.poolAction() == PoolAction.DISCARD) {
            stripes.poolSequences().discard(req.poolResourceId());
          }
          return null;
        });
  }

  @Override
  public AcquireResult deprovisionPool(ShellRequest req) {
    return submitAndAwait(
        "deprovision",
        req,
        () -> {
          AcquireResult result = driverOf(req).deprovisionPool(req);
          if (req.poolAction() == PoolAction.DISCARD) {
            stripes.poolSequences().discard(req.poolResourceId());
          }
          return result;
        });
  }

  @Override
  public String snapshot(ShellRequest req) {
    return submitAndAwait("snapshot", req, () -> driverOf(req).snapshot(req));
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    submitAndAwait(
        "restore:shell",
        req,
        () -> {
          driverOf(req).restoreSameNamespace(req, snapshotRef);
          return null;
        });
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    PoolInstructionRules.validate(req, "RESTORE");
    submitAndAwait(
        "restore:seed",
        req.slotId(),
        req,
        () -> {
          driverOf(req).restoreSameNamespace(req, snapshotRef);
          return null;
        });
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return driverOf(slot).probeHealth(slot);
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    PoolInstructionRules.validate(req, "PROBE_LOGS");
    return driverOf(req).probeLogs(req, page, size, query);
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    return driverOf(slot).probeStats(slot);
  }

  @Override
  public ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    SlotDriver driver =
        registry
            .tryGet(instance.category())
            .orElseThrow(
                () ->
                    new BadRequestException(
                        KailashErrorCode.INVALID_ARGUMENT,
                        "agent has no driver for category ["
                            + instance.category()
                            + "] (instance "
                            + instance.name()
                            + ") - this agent build does not include that plugin"));
    return driver.reconcile(instance, slots);
  }

  private <T> T submitAndAwait(String operation, ShellRequest req, KernelCall<T> body) {
    String validationOperation = operation.toUpperCase(Locale.ROOT).replace(':', '_');
    PoolInstructionRules.validate(req, validationOperation);
    String lockKey = req.poolResourceId() == null ? req.slotId() : req.poolResourceId();
    log.info(
        "[agent-kernel] submit operation={}, slotId={}, requestId={}, operationId={}, agentId={}",
        operation,
        lockKey,
        req.requestId(),
        req.operationId(),
        req.agentId());
    return stripes.execute(
        lockKey,
        req.requestId(),
        req.operationId(),
        req.agentId(),
        () -> {
          acceptSequence(req, validationOperation);
          return executeInStripe(operation, lockKey, req, body);
        });
  }

  private void acceptSequence(ShellRequest req, String validationOperation) {
    try {
      PoolInstructionRules.acceptSequence(
          stripes.poolSequences(),
          sequenceOperation(req, validationOperation),
          req.poolResourceId(),
          req.poolGeneration(),
          req.poolAttempt());
    } catch (BadRequestException e) {
      logRejectedSequence(
          validationOperation,
          req.poolResourceId() == null ? req.slotId() : req.poolResourceId(),
          req.requestId(),
          req.operationId(),
          req.agentId(),
          e);
      throw e;
    }
  }

  private void acceptSequence(SeedRequest req, String operation) {
    try {
      PoolInstructionRules.acceptSequence(
          stripes.poolSequences(),
          operation,
          req.poolResourceId(),
          req.poolGeneration(),
          req.poolAttempt());
    } catch (BadRequestException e) {
      logRejectedSequence(
          operation,
          req.poolResourceId() == null ? req.slotId() : req.poolResourceId(),
          req.requestId(),
          req.operationId(),
          req.agentId(),
          e);
      throw e;
    }
  }

  private void logRejectedSequence(
      String operation,
      String lockKey,
      String requestId,
      String operationId,
      String agentId,
      BadRequestException failure) {
    log.warn(
        "[agent-kernel] reject stale pool sequence, operation={}, slotId={}, requestId={},"
            + " operationId={}, agentId={}, reason={}",
        operation,
        lockKey,
        requestId,
        operationId,
        agentId,
        failure.getMessage());
  }

  private <T> T submitAndAwait(
      String operation, String lockKey, SeedRequest req, KernelCall<T> body) {
    log.info(
        "[agent-kernel] submit operation={}, slotId={}, requestId={}, operationId={}, agentId={}",
        operation,
        lockKey,
        req.requestId(),
        req.operationId(),
        req.agentId());
    return stripes.execute(
        lockKey,
        req.requestId(),
        req.operationId(),
        req.agentId(),
        () -> executeInStripe(operation, lockKey, req, body));
  }

  private static String sequenceOperation(ShellRequest req, String validationOperation) {
    return "DEPROVISION".equals(validationOperation) && req.poolAction() != null
        ? req.poolAction().name()
        : validationOperation;
  }

  private <T> T executeInStripe(
      String operation, String slotId, ShellRequest req, KernelCall<T> body) {
    try {
      T result = body.run();
      log.info(
          "[agent-kernel] operation {} on slot {} succeeded, requestId={}, operationId={},"
              + " agentId={}",
          operation,
          slotId,
          req.requestId(),
          req.operationId(),
          req.agentId());
      return result;
    } catch (RuntimeException e) {
      log.warn(
          "[agent-kernel] operation {} on slot {} failed: {}, requestId={}, operationId={},"
              + " agentId={}",
          operation,
          slotId,
          e.getMessage(),
          req.requestId(),
          req.operationId(),
          req.agentId(),
          e);
      throw e;
    }
  }

  private <T> T executeInStripe(
      String operation, String slotId, SeedRequest req, KernelCall<T> body) {
    try {
      T result = body.run();
      log.info(
          "[agent-kernel] operation {} on slot {} succeeded, requestId={}, operationId={},"
              + " agentId={}",
          operation,
          slotId,
          req.requestId(),
          req.operationId(),
          req.agentId());
      return result;
    } catch (RuntimeException e) {
      log.warn(
          "[agent-kernel] operation {} on slot {} failed: {}, requestId={}, operationId={},"
              + " agentId={}",
          operation,
          slotId,
          e.getMessage(),
          req.requestId(),
          req.operationId(),
          req.agentId(),
          e);
      throw e;
    }
  }

  private SlotDriver driverOf(ShellRequest req) {
    return driverOf(categoryOf(req.instance(), req.slotId()), req.slotId());
  }

  private SlotDriver driverOf(SeedRequest req) {
    return driverOf(categoryOf(req.instance(), req.slotId()), req.slotId());
  }

  private SlotDriver driverOf(Slot slot) {
    return driverOf(slot.category(), slot.slotId());
  }

  private SlotDriver driverOf(String category, String slotId) {
    return registry
        .tryGet(category)
        .orElseThrow(
            () ->
                new BadRequestException(
                    KailashErrorCode.INVALID_ARGUMENT,
                    "agent has no driver for category ["
                        + category
                        + "] (slot "
                        + slotId
                        + ") - this agent build does not include that plugin"));
  }

  private static String categoryOf(InstanceHandle instance, String slotId) {
    if (instance == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "kernel cannot route an instanceless request: slot "
              + slotId
              + " carries no instance handle (instanceless categories must reach their driver"
              + " directly, not through the agent kernel)");
    }
    return instance.category();
  }

  @FunctionalInterface
  private interface KernelCall<T> {
    T run();
  }
}
