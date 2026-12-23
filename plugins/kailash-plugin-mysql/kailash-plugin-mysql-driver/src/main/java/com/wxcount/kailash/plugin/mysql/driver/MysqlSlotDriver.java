/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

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
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class MysqlSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "mysql";

  private final MysqlPluginProperties properties;

  private final MysqlConnectionRegistry connections;

  private final MysqlSlotLifecycle lifecycle;

  private final MysqlSnapshotManager snapshots;

  private final MysqlProbe probe;

  public interface AdminConnectionFactory {
    java.sql.Connection connect(InstanceHandle instance) throws java.sql.SQLException;
  }

  private static java.sql.Connection driverManagerAdminConnection(InstanceHandle instance)
      throws java.sql.SQLException {
    return java.sql.DriverManager.getConnection(
        instance.endpoint(),
        instance.adminCredentials().username(),
        instance.adminCredentials().password());
  }

  private static java.sql.Connection driverManagerSeedConnection(SeedRequest req)
      throws java.sql.SQLException {
    MysqlConnection connection = (MysqlConnection) req.connection();
    return java.sql.DriverManager.getConnection(
        connection.deriveUrls(req.slotCredentials()).get("jdbcAuth"));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        MysqlConnectionRegistry::adminJdbcTemplate,
        MysqlConnectionRegistry::probeJdbcTemplate,
        MysqlSlotDriver::driverManagerSeedConnection,
        MysqlSlotDriver::driverManagerAdminConnection,
        new MysqldumpRunner(properties.getDumpBinary()));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        MysqlSlotDriver::driverManagerSeedConnection,
        MysqlSlotDriver::driverManagerAdminConnection,
        new MysqldumpRunner(properties.getDumpBinary()));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        seedConnections,
        MysqlSlotDriver::driverManagerAdminConnection,
        new MysqldumpRunner(properties.getDumpBinary()));
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections,
      AdminConnectionFactory adminConnections,
      MysqldumpRunner dumpRunner) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        seedConnections,
        adminConnections,
        dumpRunner);
  }

  public MysqlSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      MysqlPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory,
      SeedConnectionFactory seedConnections,
      AdminConnectionFactory adminConnections,
      MysqldumpRunner dumpRunner) {
    this.properties = properties;
    this.connections = new MysqlConnectionRegistry(jdbcFactory, probeJdbcFactory);
    this.lifecycle = new MysqlSlotLifecycle(connections, groupStore, seedConnections);
    this.snapshots =
        new MysqlSnapshotManager(
            snapshotStore, dumpRunner, properties, adminConnections, connections);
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
    return lifecycle.acquire(req);
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    lifecycle.provision(req, payload);
  }

  @Override
  public void deprovision(ShellRequest req) {
    lifecycle.deprovision(req);
  }

  @Override
  public String snapshot(ShellRequest req) {
    return snapshots.snapshot(req);
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    snapshots.restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    snapshots.restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    snapshots.restoreCrossNamespace(req, snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    snapshots.restoreCrossNamespace(req, snapshotRef);
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return snapshots.acquireWithSnapshot(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return probe.probeHealth(slot);
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    return probe.probeStats(slot);
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return probe.probeLogs(req, page, size, query);
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

  }
}
