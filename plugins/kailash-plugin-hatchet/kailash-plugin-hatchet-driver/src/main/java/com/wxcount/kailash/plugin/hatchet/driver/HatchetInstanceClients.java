/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class HatchetInstanceClients implements AutoCloseable {

  private final ConcurrentMap<InstanceHandle, HatchetAdminClient> adminByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<InstanceHandle, HatchetAdminClient> probeByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, HatchetAdminClient> adminFactory;

  private final Function<InstanceHandle, HatchetAdminClient> probeClientFactory;

  public HatchetInstanceClients() {
    this(
        HatchetInstanceClients::productionAdminClient,
        HatchetInstanceClients::productionProbeClient);
  }

  public HatchetInstanceClients(
      Function<InstanceHandle, HatchetAdminClient> adminFactory,
      Function<InstanceHandle, HatchetAdminClient> probeClientFactory) {
    this.adminFactory = adminFactory;
    this.probeClientFactory = probeClientFactory;
  }

  public HatchetAdminClient adminFor(InstanceHandle instance) {
    return adminByInstance.computeIfAbsent(instance, k -> adminFactory.apply(instance));
  }

  HatchetAdminClient probeFor(InstanceHandle instance) {
    return probeByInstance.computeIfAbsent(instance, k -> probeClientFactory.apply(instance));
  }

  static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
  }

  @Override
  public void close() {
    closeAdminClients(adminByInstance, "admin");
    closeAdminClients(probeByInstance, "probe");
  }

  private static void closeAdminClients(
      ConcurrentMap<InstanceHandle, HatchetAdminClient> clients, String label) {
    for (Map.Entry<InstanceHandle, HatchetAdminClient> entry : clients.entrySet()) {
      try {
        entry.getValue().close();
      } catch (IOException | RuntimeException e) {
        log.warn(
            "[hatchet-driver] close {} client failed, continuing with remaining cleanup:"
                + " instance={}",
            label,
            entry.getKey().name(),
            e);
      }
    }
    clients.clear();
  }

  static HatchetAdminClient productionAdminClient(InstanceHandle instance) {
    requireManagementPlaneInfo(instance);
    return HatchetAdminClient.create(instance.managementUrl(), instance.adminCredentials());
  }

  static HatchetAdminClient productionProbeClient(InstanceHandle instance) {
    requireManagementPlaneInfo(instance);
    return HatchetAdminClient.createProbe(instance.managementUrl(), instance.adminCredentials());
  }

  private static void requireManagementPlaneInfo(InstanceHandle instance) {
    if (instance.managementUrl() == null || instance.adminCredentials() == null) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "hatchet instance registration requires managementUrl and adminCredentials (username ="
              + " admin email): instance "
              + instance.name());
    }
  }
}
