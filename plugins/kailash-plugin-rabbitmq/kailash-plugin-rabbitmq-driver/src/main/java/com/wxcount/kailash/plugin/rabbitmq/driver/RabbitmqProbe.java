/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.rabbitmq.http.client.domain.QueueInfo;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqIdentifierValidator;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class RabbitmqProbe {

  private RabbitmqProbe() {}

  public static InstanceHealth probeInstanceHealth(
      InstanceHandle instance, Function<InstanceHandle, RabbitmqAdmin> adminFor) {
    try {
      adminFor.apply(instance).checkHealthy();
      return InstanceHealth.up("rabbitmq healthchecks ok");
    } catch (BadRequestException e) {

      throw e;
    } catch (RuntimeException e) {
      log.warn(
          "[rabbitmq-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("rabbitmq healthcheck failed: " + e.getMessage());
    }
  }

  public static ProbeResult.HealthProbe probeHealth(
      Slot slot, Function<Slot, RabbitmqAdmin> adminFor) {
    try {
      boolean up = adminFor.apply(slot).vhostUp(lookupVhost(slot));
      return new ProbeResult.HealthProbe(
          slot.slotId(), slot.status(), up ? "UP" : "DOWN", Instant.now());
    } catch (BadRequestException e) {

      throw e;
    } catch (RuntimeException e) {
      log.warn("[rabbitmq-driver] probeHealth failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "DOWN", Instant.now());
    }
  }

  public static ProbeResult.StatsProbe probeStats(
      Slot slot, Function<Slot, RabbitmqAdmin> adminFor) {
    String vhost = lookupVhost(slot);
    RabbitmqAdmin admin = adminFor.apply(slot);
    try {
      List<QueueInfo> queues = admin.listQueueDetails(vhost);
      long totalMessages = queues.stream().mapToLong(QueueInfo::getTotalMessages).sum();
      return new ProbeResult.StatsProbe(
          slot.slotId(), queues.size(), String.valueOf(totalMessages), Map.of("vhost", vhost));
    } catch (RuntimeException e) {
      log.warn("[rabbitmq-driver] probeStats failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    }
  }

  public static ProbeResult.LogsProbe probeLogs(
      ShellRequest req, int page, int size, String query) {
    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
  }

  private static String lookupVhost(Slot slot) {
    String resourceName = slot.resourceName();
    if (resourceName == null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "rabbitmq slot has no vhost name mapping to look up, slotId="
              + slot.slotId()
              + " (possibly already released by deprovision or initial acquire failed, please retry).");
    }
    return RabbitmqIdentifierValidator.validateIdentifier(resourceName, "resourceName");
  }
}
