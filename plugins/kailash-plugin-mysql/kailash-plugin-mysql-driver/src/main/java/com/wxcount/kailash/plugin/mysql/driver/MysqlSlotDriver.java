/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.exception.BaseException;
import com.wxcount.kailash.plugin.mysql.MysqlConnection;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
public class MysqlSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "mysql";

  private final MysqlPluginProperties properties;

  private final MysqlConnectionRegistry connections;

  private final MysqlSlotLifecycle lifecycle;

  private final MysqlSnapshotManager snapshots;

  private final MysqlProbe probe;

  private static Connection driverManagerSeedConnection(SeedRequest req) throws SQLException {
    MysqlConnection connection = (MysqlConnection) req.connection();
    return DriverManager.getConnection(
        connection.deriveUrls(req.slotCredentials()).get("jdbcAuth"));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore) {
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        MysqlConnectionRegistry::adminJdbcTemplate,
        MysqlConnectionRegistry::probeJdbcTemplate,
        MysqlSlotDriver::driverManagerSeedConnection,
        new MysqldumpRunner(properties.getDumpBinary()));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory) {
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        MysqlSlotDriver::driverManagerSeedConnection,
        new MysqldumpRunner(properties.getDumpBinary()));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections) {
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        seedConnections,
        new MysqldumpRunner(properties.getDumpBinary()));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections,
      MysqldumpRunner dumpRunner) {
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        seedConnections,
        dumpRunner);
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory,
      SeedConnectionFactory seedConnections,
      MysqldumpRunner dumpRunner) {
    this.properties = properties;
    this.connections = new MysqlConnectionRegistry(jdbcFactory, probeJdbcFactory);
    this.lifecycle = new MysqlSlotLifecycle(connections, groupMembership, seedConnections);
    this.snapshots =
        new MysqlSnapshotManager(
            snapshotStore, dumpRunner, properties, seedConnections, connections);
    this.probe = new MysqlProbe(catalog, connections, lifecycle);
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
    return List.of("8.*", "9.*");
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
    return probe.probeInstanceHealth(instance);
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
    AcquireResult result;
    try {
      result = lifecycle.acquire(req);
    } catch (RuntimeException | Error e) {
      logLifecycle(
          "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    }
    logLifecycle(
        "acquire",
        req,
        result.resourceName(),
        "SUCCESS",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        null);
    return result;
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("provision", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      lifecycle.provision(req, payload);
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
      lifecycle.deprovision(req);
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
    boolean lifecycleFailed = false;
    try {
      return snapshots.snapshot(req);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "snapshot",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      snapshots.restoreSameNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreSameNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      snapshots.restoreSameNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreSameNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      snapshots.restoreCrossNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreCrossNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreCrossNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      snapshots.restoreCrossNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreCrossNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreCrossNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return snapshots.acquireWithSnapshot(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeHealth", slot, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return probe.probeHealth(slot);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeHealth",
            slot,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeStats", slot, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return probe.probeStats(slot);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeStats",
            slot,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeLogs", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return probe.probeLogs(req, page, size, query);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeLogs", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeLogs",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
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
          "[mysql-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
          "[mysql-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
