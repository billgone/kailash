/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.embedded;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agentcore.kernel.AgentKernel;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;

public class EmbeddedAgentDispatcher implements SlotDriver {

  private static final String STATIC_METADATA_UNAVAILABLE =
      "static metadata not available on dispatcher; read from instance registry";

  private final AgentKernel kernel;

  private final InstanceCatalog catalog;

  public EmbeddedAgentDispatcher(AgentKernel kernel, InstanceCatalog catalog) {
    this.kernel = kernel;
    this.catalog = catalog;
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    return kernel.acquire(enrich(req));
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return kernel.acquireWithSnapshot(enrich(req), payload, snapshotRef);
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    kernel.provision(enrich(req), payload);
  }

  @Override
  public void deprovision(ShellRequest req) {
    if (req.poolAction() == PoolAction.RECYCLE || req.poolAction() == PoolAction.DISCARD) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "embedded pooled "
              + req.poolAction()
              + " must use deprovisionPool, resourceId="
              + req.poolResourceId());
    }
    kernel.deprovision(enrich(req));
  }

  @Override
  public String snapshot(ShellRequest req) {
    return kernel.snapshot(enrich(req));
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    kernel.restoreSameNamespace(enrich(req), snapshotRef);
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    kernel.restoreSameNamespace(enrich(req), snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return kernel.probeHealth(slot);
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return kernel.probeLogs(enrich(req), page, size, query);
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    return kernel.probeStats(slot);
  }

  @Override
  public ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    return kernel.reconcile(catalog.require(instance.category(), instance.name()), slots);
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

  private ShellRequest enrich(ShellRequest req) {
    if (req.instance() == null) {
      return req;
    }
    InstanceHandle full = catalog.require(req.instance().category(), req.instance().name());
    return new ShellRequest(
        req.slotId(),
        req.resourceName(),
        req.slotUsername(),
        req.spec(),
        full,
        req.consumerSpec(),
        req.tenantId(),
        req.credentialGroupId(),
        req.poolAction(),
        req.poolResourceId(),
        req.poolGeneration(),
        req.poolAttempt(),
        req.poolNextSchema(),
        req.poolNextRole(),
        req.poolNextPassword(),
        req.poolPrepareEndpoint(),
        req.poolPreparePoolEndpoint(),
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolWorker());
  }

  @Override
  public AcquireResult deprovisionPool(ShellRequest req) {
    return kernel.deprovisionPool(enrich(req));
  }

  private SeedRequest enrich(SeedRequest req) {
    if (req.instance() == null) {
      return req;
    }
    InstanceHandle full = catalog.require(req.instance().category(), req.instance().name());
    return new SeedRequest(
        req.slotId(),
        req.resourceName(),
        req.slotCredentials(),
        req.connection(),
        full,
        req.tenantId(),
        req.poolResourceId(),
        req.poolGeneration(),
        req.poolAttempt(),
        req.requestId(),
        req.operationId(),
        req.agentId());
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, STATIC_METADATA_UNAVAILABLE);
  }
}
