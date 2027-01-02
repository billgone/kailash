/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.chrome.ChromeConnection;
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
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.net.URI;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class ChromeSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "chrome";

  public static final String PROXY_PORT_ALLOWLIST_ATTRIBUTE = "proxy-port-allowlist";

  private static final String WILDCARD_TENANT = "*";

  private static final ObjectMapper ALLOWLIST_MAPPER = new ObjectMapper();

  private final InstanceCatalog catalog;

  private final ChromePluginProperties properties;

  private final ChromeCdpAdmin admin;

  public ChromeSlotDriver(
      InstanceCatalog catalog, ChromePluginProperties properties, ChromeCdpAdmin admin) {
    this.catalog = catalog;
    this.properties = properties;
    this.admin = admin;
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
  public boolean requiresAdminCredentials() {
    return false;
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
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    int statusCode;
    try {
      statusCode = admin.fetchVersionStatusCode(instance.endpoint());
    } catch (ChromeCdpAdmin.ChromeCdpAdminException e) {

      log.warn(
          "[chrome-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down(e.getMessage());
    } catch (InterruptedException e) {

      Thread.currentThread().interrupt();
      log.warn(
          "[chrome-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          "interrupted",
          e);
      return InstanceHealth.down("/json/version probe interrupted");
    }
    try {
      List<String> ids = admin.listBrowserContextIds(instance.endpoint());
      return InstanceHealth.up(
          "/json/version HTTP " + statusCode + ", browserContexts=" + ids.size(), Set.copyOf(ids));
    } catch (BadRequestException e) {

      throw e;
    } catch (RuntimeException e) {

      log.warn(
          "[chrome-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down(
          "/json/version HTTP " + statusCode + " but getBrowserContexts failed: " + e);
    }
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
    ShellSpec spec = req.spec();

    if (spec.requestedCredentials() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "chrome driver does not support credential groups (requestedCredentials); supported by"
              + " the minio, postgresql, elasticsearch, mysql and rabbitmq drivers");
    }
    if (spec.precreateResource() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "chrome driver does not support precreateResource override (shared resident instance with"
              + " browser context isolation, no resource entity to create)");
    }
    Integer proxyPort = spec.proxyPort();
    InstanceHandle instance = requireShellInstance(req);
    if (proxyPort != null) {

      requireProxyPortAllowed(instance, req.tenantId(), proxyPort);
    }
    try {

      String contextId = admin.createShell(instance.endpoint(), proxyPort);

      ChromeConnection connection = connectionOf(publicBaseUrlOf(instance), req.slotId());
      if (log.isDebugEnabled()) {
        log.debug(
            "[chrome-driver] acquire ok: slotId={}, instance={}, contextId={}",
            req.slotId(),
            instance.name(),
            contextId);
      }
      logLifecycle(
          "acquire",
          req,
          contextId,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new AcquireResult(null, contextId, connection);
    } catch (ChromeCdpAdmin.ShellBuildException e) {
      logLifecycle(
          "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);

      disposeHalfBuiltContext(req, instance, e.contextId(), e.cause());
      throw unwrappedCause(e);
    }
  }

  private static void requireProxyPortAllowed(
      InstanceHandle instance, String tenantId, int proxyPort) {
    String raw = instance.attributes().get(PROXY_PORT_ALLOWLIST_ATTRIBUTE);
    if (!StringUtils.hasText(raw)) {

      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "chrome instance "
              + instance.name()
              + " does not allow proxyPort="
              + proxyPort
              + " (no proxy-port-allowlist attribute; tenantId="
              + tenantId
              + ")");
    }
    JsonNode allowlist;
    try {
      allowlist = ALLOWLIST_MAPPER.readTree(raw);
    } catch (JacksonException e) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "chrome instance "
              + instance.name()
              + " attribute proxy-port-allowlist is not valid JSON: "
              + e.getMessage());
    }
    String lookupKey = tenantId == null ? WILDCARD_TENANT : tenantId;
    JsonNode ports = allowlist.path(lookupKey);
    if (!ports.isArray() || ports.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "chrome instance "
              + instance.name()
              + " does not allow proxyPort="
              + proxyPort
              + " (no proxy-port-allowlist entry for tenantId="
              + tenantId
              + (tenantId == null ? ", wildcard key absent)" : ")"));
    }
    for (JsonNode port : ports) {
      if (port.asInt(-1) == proxyPort) {
        return;
      }
    }
    throw new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "chrome instance "
            + instance.name()
            + " does not allow proxyPort="
            + proxyPort
            + " for tenantId="
            + tenantId);
  }

  private String publicBaseUrlOf(InstanceHandle instance) {
    String fromInstance = instance.attributes().get(InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE);
    return StringUtils.hasText(fromInstance) ? fromInstance : properties.getPublicBaseUrl();
  }

  static ChromeConnection connectionOf(String publicBaseUrl, String slotId) {
    URI uri = URI.create(publicBaseUrl);
    String scheme = uri.getScheme();
    if (!"http".equals(scheme) && !"https".equals(scheme)) {
      throw badPublicBaseUrl(publicBaseUrl, "scheme must be http or https");
    }
    if (uri.getHost() == null || uri.getHost().isEmpty()) {
      throw badPublicBaseUrl(publicBaseUrl, "missing host");
    }
    if (uri.getPort() < 0) {
      throw badPublicBaseUrl(
          publicBaseUrl, "missing port (configured form is http://<host>:<port>)");
    }
    return new ChromeConnection(
        scheme, uri.getHost(), uri.getPort(), "/api/slots/" + slotId + "/cdp");
  }

  private static IllegalArgumentException badPublicBaseUrl(String publicBaseUrl, String detail) {
    return new IllegalArgumentException(
        "invalid chrome public-base-url: " + detail + ": " + publicBaseUrl);
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("provision", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {

      if (payload == null) {
        return;
      }
      throw unsupported(
          "chrome slots do not support seed (ChromeSlotSpec carries no seed field; a browser context"
              + " takes no initialization data)");
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "provision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "provision",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      InstanceHandle instance = requireShellInstance(req);
      String contextId = req.resourceName();
      ChromeCdpAdmin.DisposeOutcome outcome =
          admin.disposeBrowserContext(instance.endpoint(), contextId);
      if (outcome.alreadyGone()) {
        log.warn(
            "[chrome-driver] deprovision found context already gone (chrome restarted?),"
                + " idempotent success: slotId={}, contextId={}, chromeError={}",
            req.slotId(),
            contextId,
            outcome.goneReason());
        return;
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[chrome-driver] deprovision ok: slotId={}, instance={}, contextId={}",
            req.slotId(),
            instance.name(),
            contextId);
      }
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "deprovision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "deprovision",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public String snapshot(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("snapshot", req, "START", 0L, null);
    UnsupportedOperationException failure =
        unsupported(
            "chrome slots do not support snapshot (browser contexts carry no snapshot semantics)");
    logLifecycle(
        "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, failure);
    throw failure;
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);
    UnsupportedOperationException failure =
        unsupported(
            "chrome slots do not support restore (browser contexts carry no snapshot semantics)");
    logLifecycle(
        "restoreSameNamespace",
        req,
        "FAILURE",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        failure);
    throw failure;
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);
    UnsupportedOperationException failure =
        unsupported(
            "chrome slots do not support restore (browser contexts carry no snapshot semantics)");
    logLifecycle(
        "restoreSameNamespace",
        req,
        "FAILURE",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        failure);
    throw failure;
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    UnsupportedOperationException failure =
        unsupported(
            "chrome slots do not support snapshot template distribution (browser contexts carry no"
                + " snapshot semantics)");
    logLifecycle(
        "restoreCrossNamespace",
        req,
        "FAILURE",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        failure);
    throw failure;
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    UnsupportedOperationException failure =
        unsupported(
            "chrome slots do not support snapshot template distribution (browser contexts carry no"
                + " snapshot semantics)");
    logLifecycle(
        "restoreCrossNamespace",
        req,
        "FAILURE",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        failure);
    throw failure;
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeHealth", slot, "START", 0L, null);
    InstanceHandle instance = requireInstance(slot);
    String contextId = slot.resourceName();
    long targetCount;
    try {
      targetCount = admin.countTargetsInContext(instance.endpoint(), contextId);
    } catch (RuntimeException e) {
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn(
          "[chrome-driver] probeHealth failed: slotId={}, contextId={}",
          slot.slotId(),
          contextId,
          e);
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(
          slot.slotId(), slot.status(), "DOWN: transient CDP probe failed: " + e, Instant.now());
    }
    String detail = "context=" + contextId + ", targets=" + targetCount;
    String healthDetail =
        targetCount >= 1
            ? "UP: " + detail
            : "DOWN: " + detail + " (about:blank shell target missing — chrome restarted?)";
    logLifecycle(
        "probeHealth",
        slot,
        "SUCCESS",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        null);
    return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), healthDetail, Instant.now());
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeLogs", req, "START", 0L, null);
    UnsupportedOperationException failure =
        unsupported("chrome slots do not support logs (browser contexts carry no log semantics)");
    logLifecycle(
        "probeLogs",
        req,
        "FAILURE",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        failure);
    throw failure;
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeStats", slot, "START", 0L, null);
    InstanceHandle instance = requireInstance(slot);
    String contextId = slot.resourceName();
    try {
      long targetCount = admin.countTargetsInContext(instance.endpoint(), contextId);
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(
          slot.slotId(),
          targetCount,
          "n/a",
          Map.of("contextId", contextId, "targetCount", targetCount));
    } catch (RuntimeException e) {
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn(
          "[chrome-driver] probeStats failed: slotId={}, contextId={}",
          slot.slotId(),
          contextId,
          e);
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(slot.slotId(), -1L, "unknown", Map.of());
    }
  }

  private static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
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

  private void disposeHalfBuiltContext(
      ShellRequest req, InstanceHandle instance, String contextId, RuntimeException cause) {
    log.warn(
        "[chrome-driver] acquire failed, disposing half-built context: slotId={}, instance={},"
            + " contextId={}",
        req.slotId(),
        instance.name(),
        contextId,
        cause);
    try {
      admin.disposeBrowserContext(instance.endpoint(), contextId);
    } catch (RuntimeException cleanupFailure) {
      log.warn(
          "[chrome-driver] half-built context dispose failed (orphan context may remain, manual"
              + " cleanup needed): slotId={}, contextId={}",
          req.slotId(),
          contextId,
          cleanupFailure);
    }
  }

  private static RuntimeException unwrappedCause(ChromeCdpAdmin.ShellBuildException shellBuild) {
    return shellBuild.cause();
  }

  private static UnsupportedOperationException unsupported(String message) {
    return new UnsupportedOperationException(message);
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }

  private void logLifecycle(
      String operation,
      ShellRequest req,
      String resourceName,
      String outcome,
      long durationMs,
      Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        resourceName,
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, ShellRequest req, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        req.resourceName(),
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, SeedRequest req, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        req.resourceName(),
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, Slot slot, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        slot.slotId(),
        slot.instance() == null ? null : slot.instance().name(),
        slot.resourceName(),
        null,
        null,
        slot.instance() == null ? null : slot.instance().agentId(),
        null,
        durationMs,
        failure);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  private void logLifecycle(
      String operation,
      String outcome,
      String slotId,
      String instanceName,
      String resourceName,
      String requestId,
      String operationId,
      String agentId,
      Long attempt,
      long durationMs,
      Throwable failure) {
    if (failure == null) {
      log.info(
          "[chrome-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
          requestId,
          operationId,
          agentId,
          attempt,
          durationMs,
          outcome);
    } else {
      log.error(
          "[chrome-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={} errorType={} errorReason={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
          requestId,
          operationId,
          agentId,
          attempt,
          durationMs,
          outcome,
          failure.getClass().getSimpleName(),
          safeFailureReason(failure));
    }
  }

  private static String safeFailureReason(Throwable failure) {
    if (failure instanceof BaseException base) {
      return base.getCode();
    }
    if (failure instanceof SQLException sql && sql.getSQLState() != null) {
      return sql.getSQLState();
    }
    if (failure instanceof UnsupportedOperationException) {
      return "unsupported_operation";
    }
    return "unclassified";
  }
}
