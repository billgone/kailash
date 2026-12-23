/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.hatchet.HatchetConnection;
import com.wxcount.kailash.plugin.hatchet.HatchetSlotSpec;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.CloseResource"})
@Slf4j
public class HatchetSlotDriver implements SlotDriver {

  public static final String CATEGORY_ID = "hatchet";

  private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

  private final InstanceCatalog catalog;

  private final HatchetPluginProperties properties;

  private final HatchetInstanceClients instanceClients;

  private final HatchetSchedulerPartitionAssigner partitionAssigner;

  private final HatchetSnapshotSupport snapshotSupport;

  public HatchetSlotDriver(
      InstanceCatalog catalog,
      HatchetPluginProperties properties,
      HatchetInstanceClients instanceClients,
      HatchetSnapshotSupport snapshotSupport,
      HatchetSchedulerPartitionAssigner partitionAssigner) {
    this.catalog = catalog;
    this.properties = properties;
    this.instanceClients = instanceClients;
    this.snapshotSupport = snapshotSupport;
    this.partitionAssigner = partitionAssigner;
  }

  @Override
  public String categoryId() {
    return CATEGORY_ID;
  }

  @Override
  public int maxCapacity() {
    return properties.getMaxCapacity();
  }

  @Override
  public List<String> supportedVersions() {
    return List.of();
  }

  @Override
  public boolean requiresInstances() {
    return true;
  }

  @Override
  public boolean requiresAdminCredentials() {
    return true;
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    try (HatchetAdminSession _ = instanceClients.probeFor(instance).openSession()) {
      return InstanceHealth.up("management plane login ok: " + instance.managementUrl());
    } catch (BadRequestException e) {

      throw e;
    } catch (RuntimeException e) {
      log.warn(
          "[hatchet-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("management plane login failed: " + e.getMessage());
    }
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    if (spec.requestedCredentials() != null) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "hatchet driver does not support credential groups (requestedCredentials); supported by"
              + " the minio, postgresql, elasticsearch, mysql and rabbitmq drivers");
    }
    if (Boolean.FALSE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "hatchet driver does not support precreateResource=false (acquire always creates an empty tenant resource shell)");
    }
    InstanceHandle instance = HatchetInstanceClients.requireShellInstance(req);

    HatchetConnection connection = connectionOf(instance);
    HatchetAdminClient admin = instanceClients.adminFor(instance);
    String slug = "kailash-slot-" + req.slotId();

    String tenantId = null;
    try (HatchetAdminSession session = admin.openSession()) {
      tenantId = createTenantReusingOwnPartial(session, admin, slug);

      String token = admin.mintToken(tenantId, slug).token();

      partitionAssigner.assignSchedulerPartition(req, tenantId);
      log.info(
          "[hatchet-driver] acquire ok: slotId={}, slug={}, tenantId={}",
          req.slotId(),
          slug,
          tenantId);

      return new AcquireResult(new SlotCredentials(null, null, token), tenantId, connection);
    } catch (InternalErrorException e) {
      if (SlotErrorCode.PROVISION_FAILED.equals(e.getErrorCode())) {

        cleanupPartialTenantQuietly(req, admin, tenantId, "acquire");
        throw e;
      }

      log.error("[hatchet-driver] acquire failed: slotId={}, slug={}", req.slotId(), slug, e);
      cleanupPartialTenantQuietly(req, admin, tenantId, "acquire");
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    } catch (RuntimeException e) {
      log.error("[hatchet-driver] acquire failed: slotId={}, slug={}", req.slotId(), slug, e);
      cleanupPartialTenantQuietly(req, admin, tenantId, "acquire");
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  private void cleanupPartialTenantQuietly(
      ShellRequest req, HatchetAdminClient admin, String tenantId, String verb) {
    if (tenantId == null) {
      return;
    }
    try {
      revokeAllTokens(admin, req.slotId(), tenantId);
      deleteTenant(admin, req.slotId(), tenantId);
      log.info(
          "[hatchet-driver] {} failure self-cleanup ok (tokens revoked + tenant deleted):"
              + " slotId={}, tenantId={}",
          verb,
          req.slotId(),
          tenantId);
    } catch (RuntimeException cleanupEx) {
      log.warn(
          "[hatchet-driver] {} failure self-cleanup failed (partial tenant may remain, slug-collision"
              + " reuse on retry can converge): slotId={}, tenantId={}",
          verb,
          req.slotId(),
          tenantId,
          cleanupEx);
    }
  }

  private String createTenantReusingOwnPartial(
      HatchetAdminSession session, HatchetAdminClient admin, String slug) {
    try {
      return session.createTenant(slug, slug);
    } catch (TenantSlugConflictException e) {
      HatchetAdminClient.TenantInfo existing =
          session
              .findTenantBySlug(slug)
              .orElseThrow(
                  () ->
                      new InternalErrorException(
                          SlotErrorCode.PROVISION_FAILED,
                          "slug conflicted but memberships did not find the tenant (engine behavior drift, IT double-checks): slug="
                              + slug,
                          e));
      List<HatchetAdminClient.TokenInfo> tokens = admin.listTokens(existing.id());
      for (HatchetAdminClient.TokenInfo t : tokens) {
        admin.revokeToken(t.id());
      }
      log.info(
          "[hatchet-driver] reuse own partial tenant after slug conflict: slug={}, tenantId={},"
              + " revokedTokens={}",
          slug,
          existing.id(),
          tokens.size());
      return existing.id();
    }
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {

  }

  @Override
  public void deprovision(ShellRequest req) {
    String tenantId = req.resourceName();

    HatchetAdminClient admin =
        instanceClients.adminFor(HatchetInstanceClients.requireShellInstance(req));
    revokeAllTokens(admin, req.slotId(), tenantId);
    deleteTenant(admin, req.slotId(), tenantId);
    log.info(
        "[hatchet-driver] deprovision ok (tokens revoked + tenant deleted): slotId={}, tenantId={}",
        req.slotId(),
        tenantId);
  }

  private void revokeAllTokens(HatchetAdminClient admin, String slotId, String tenantId) {
    List<HatchetAdminClient.TokenInfo> tokens;
    try {
      tokens = admin.listTokens(tenantId);
    } catch (HatchetManagementException e) {
      if (e.getStatus() != null && e.getStatus() == 404) {
        log.info(
            "[hatchet-driver] tenant already gone (404 on listTokens = no tokens to"
                + " revoke, target state reached): slotId={}, tenantId={}",
            slotId,
            tenantId);
        tokens = List.of();
      } else {
        log.error(
            "[hatchet-driver] list tokens failed: slotId={}, tenantId={}, status={}",
            slotId,
            tenantId,
            e.getStatus(),
            e);
        throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
      }
    } catch (RuntimeException e) {

      log.error(
          "[hatchet-driver] list tokens failed (non-HME): slotId={}, tenantId={}",
          slotId,
          tenantId,
          e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
    try {
      for (HatchetAdminClient.TokenInfo t : tokens) {
        admin.revokeToken(t.id());
      }
    } catch (RuntimeException e) {

      log.error(
          "[hatchet-driver] revoke tokens failed: slotId={}, tenantId={}", slotId, tenantId, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
  }

  private void deleteTenant(HatchetAdminClient admin, String slotId, String tenantId) {
    try {
      admin.deleteTenant(tenantId);
      if (log.isDebugEnabled()) {
        log.debug(
            "[hatchet-driver] delete tenant executed: slotId={}, tenantId={}", slotId, tenantId);
      }
    } catch (RuntimeException e) {
      log.error(
          "[hatchet-driver] delete tenant failed: slotId={}, tenantId={}", slotId, tenantId, e);
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "delete hatchet tenant failed: " + e.getMessage(), e);
    }
  }

  @Override
  public String snapshot(ShellRequest req) {
    return snapshotSupport.takeSnapshot(req);
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    snapshotSupport.restoreSame(req, snapshotRef);
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {

  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    throw unsupported(
        "hatchet does not support snapshot template distribution (snapshots are rollback-reset"
            + " baselines, not replicable content; true tenant copy is tracked in docs/18)");
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    throw unsupported(
        "hatchet does not support snapshot template distribution (snapshots are rollback-reset"
            + " baselines, not replicable content; true tenant copy is tracked in docs/18)");
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    String tenantId = slot.resourceName();

    HatchetAdminClient admin = instanceClients.adminFor(requireInstance(slot));
    try (HatchetAdminSession session = admin.openSession()) {
      boolean present = session.findTenant(tenantId).isPresent();
      return new ProbeResult.HealthProbe(
          slot.slotId(), slot.status(), present ? "UP" : "DOWN", Instant.now());
    } catch (RuntimeException e) {
      log.error(
          "[hatchet-driver] probeHealth failed: slotId={}, tenantId={}",
          slot.slotId(),
          tenantId,
          e);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "DOWN", Instant.now());
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    String tenantId = slot.resourceName();

    try (HatchetAdminSession session =
        instanceClients.adminFor(requireInstance(slot)).openSession()) {
      JsonNode queueMetrics = session.queueMetrics(tenantId);
      JsonNode taskStats = session.taskStats(tenantId);

      long backlog = 0;
      JsonNode queues = queueMetrics.path("queues");
      if (queues.isObject()) {
        for (JsonNode q : queues) {
          backlog +=
              q.path("numQueued").asLong(0)
                  + q.path("numRunning").asLong(0)
                  + q.path("numPending").asLong(0);
        }
      }
      Map<String, Object> extra = new ConcurrentHashMap<>();
      extra.put("queueMetrics", jsonToMap(queueMetrics));
      extra.put("taskStats", jsonToMap(taskStats));
      return new ProbeResult.StatsProbe(slot.slotId(), backlog, "0b", extra);
    }
  }

  private static Map<String, Object> jsonToMap(JsonNode node) {
    @SuppressWarnings("unchecked")
    Map<String, Object> out = JSON_MAPPER.convertValue(node, Map.class);
    return out;
  }

  private InstanceHandle requireInstance(Slot slot) {
    InstanceDescriptor instance = slot.instance();
    if (instance == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return catalog.require(CATEGORY_ID, instance.name());
  }

  static HatchetConnection connectionOf(InstanceHandle instance) {
    String endpoint = instance.endpoint();
    if (endpoint == null || endpoint.isEmpty() || endpoint.contains("://")) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid hatchet instance endpoint (registered form is the bare <host>:<port> gRPC"
              + " address): "
              + endpoint);
    }
    String host;
    int portFrom;
    if (endpoint.startsWith("[")) {

      int bracketEnd = endpoint.indexOf(']');
      if (bracketEnd < 0) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "invalid hatchet instance endpoint (unterminated IPv6 bracket): " + endpoint);
      }
      host = endpoint.substring(1, bracketEnd);
      portFrom = bracketEnd + 1;
    } else {
      int colon = endpoint.lastIndexOf(':');
      if (colon <= 0) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "invalid hatchet instance endpoint (missing :<port>): " + endpoint);
      }
      host = endpoint.substring(0, colon);
      portFrom = colon;
    }
    if (host.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid hatchet instance endpoint (empty host): " + endpoint);
    }
    if (portFrom >= endpoint.length() || endpoint.charAt(portFrom) != ':') {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid hatchet instance endpoint (missing :<port>): " + endpoint);
    }
    String portPart = endpoint.substring(portFrom + 1);
    if (!portPart.chars().allMatch(Character::isDigit) || portPart.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid hatchet instance endpoint (port is not a number: "
              + portPart
              + "): "
              + endpoint);
    }
    return new HatchetConnection(null, host, Integer.valueOf(portPart), instance.managementUrl());
  }

  private static UnsupportedOperationException unsupported(String message) {
    return new UnsupportedOperationException(message);
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }
}
