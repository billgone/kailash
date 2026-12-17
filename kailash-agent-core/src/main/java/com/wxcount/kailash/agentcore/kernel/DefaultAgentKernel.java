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
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.Collection;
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
    return submitAndAwait("acquire", req.slotId(), () -> driverOf(req).acquire(req));
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return submitAndAwait(
        "acquireWithSnapshot",
        req.slotId(),
        () -> driverOf(req).acquireWithSnapshot(req, payload, snapshotRef));
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    submitAndAwait(
        "provision",
        req.slotId(),
        () -> {
          driverOf(req).provision(req, payload);
          return null;
        });
  }

  @Override
  public void deprovision(ShellRequest req) {
    submitAndAwait(
        "deprovision",
        req.slotId(),
        () -> {
          driverOf(req).deprovision(req);
          return null;
        });
  }

  @Override
  public String snapshot(ShellRequest req) {
    return submitAndAwait("snapshot", req.slotId(), () -> driverOf(req).snapshot(req));
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    submitAndAwait(
        "restore:shell",
        req.slotId(),
        () -> {
          driverOf(req).restoreSameNamespace(req, snapshotRef);
          return null;
        });
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    submitAndAwait(
        "restore:seed",
        req.slotId(),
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

  private <T> T submitAndAwait(String operation, String slotId, KernelCall<T> body) {
    log.info("[agent-kernel] submit operation={}, slotId={}", operation, slotId);
    return stripes.execute(slotId, () -> executeInStripe(operation, slotId, body));
  }

  private <T> T executeInStripe(String operation, String slotId, KernelCall<T> body) {
    try {
      T result = body.run();
      log.info("[agent-kernel] operation {} on slot {} succeeded", operation, slotId);
      return result;
    } catch (RuntimeException e) {
      log.warn(
          "[agent-kernel] operation {} on slot {} failed: {}",
          operation,
          slotId,
          e.getMessage(),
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
