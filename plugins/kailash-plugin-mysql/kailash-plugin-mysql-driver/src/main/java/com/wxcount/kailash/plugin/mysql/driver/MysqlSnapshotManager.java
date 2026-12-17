/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.mysql.MysqlIdentifierValidator;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSlotDriver.AdminConnectionFactory;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.JacksonException;

@Slf4j

@SuppressWarnings("PMD.CouplingBetweenObjects")
final class MysqlSnapshotManager {

  static final String SNAPSHOT_REF_PREFIX = "mysql-snap-";

  private final SnapshotStore snapshotStore;

  private final MysqldumpRunner dumpRunner;

  private final MysqlPluginProperties properties;

  private final AdminConnectionFactory adminConnections;

  private final MysqlConnectionRegistry connections;

  MysqlSnapshotManager(
      SnapshotStore snapshotStore,
      MysqldumpRunner dumpRunner,
      MysqlPluginProperties properties,
      AdminConnectionFactory adminConnections,
      MysqlConnectionRegistry connections) {
    this.snapshotStore = Objects.requireNonNull(snapshotStore, "snapshotStore");
    this.dumpRunner = Objects.requireNonNull(dumpRunner, "dumpRunner");
    this.properties = Objects.requireNonNull(properties, "properties");
    this.adminConnections = Objects.requireNonNull(adminConnections, "adminConnections");
    this.connections = Objects.requireNonNull(connections, "connections");
  }

  String snapshot(ShellRequest req) {
    String database =
        MysqlIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    String ref = SNAPSHOT_REF_PREFIX + UUID.randomUUID();
    InstanceHandle instance = connections.requireShellInstance(req);
    JdbcTemplate jdbc = connections.jdbcFor(instance);
    Map<String, TableDump> tables = new ConcurrentHashMap<>();
    Map<String, Long> autoIncrements = new ConcurrentHashMap<>();

    List<String> insertOrder;
    long totalBytes;

    byte[] schemaDdlBytes = dumpRunner.dump(instance, database);
    totalBytes = schemaDdlBytes.length;
    if (totalBytes > properties.getSnapshotMaxBytes()) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "mysql snapshot exceeds memory limit "
              + properties.getSnapshotMaxBytes()
              + " bytes (database="
              + database
              + ", schema DDL alone is "
              + totalBytes
              + " bytes) — not silently truncated; raise kailash.plugin.mysql.snapshot-max-bytes or reduce schema size");
    }

    try (java.sql.Connection conn =
            Objects.requireNonNull(
                    jdbc.getDataSource(),
                    "JdbcTemplate DataSource is null (instance connection not initialized?)")
                .getConnection();
        java.sql.Statement stmt = conn.createStatement()) {

      List<String> tableNames =
          jdbc.queryForList(
              "SELECT table_name FROM information_schema.tables"
                  + " WHERE table_schema = ? AND table_type = 'BASE TABLE' ORDER BY table_name",
              String.class,
              database);

      insertOrder = topologicalSortByFk(jdbc, database, tableNames);

      for (String table : tableNames) {
        guardSnapshotIdentifier(table, SlotErrorCode.SNAPSHOT_FAILED, "table name");
        TableDump dump = dumpTable(stmt, database, table);
        tables.put(table, dump);
        totalBytes += estimateBytes(dump);
        if (totalBytes > properties.getSnapshotMaxBytes()) {
          throw new InternalErrorException(
              SlotErrorCode.SNAPSHOT_FAILED,
              "mysql snapshot exceeds memory limit "
                  + properties.getSnapshotMaxBytes()
                  + " bytes (database="
                  + database
                  + ", already read "
                  + totalBytes
                  + " bytes) — not silently truncated; raise kailash.plugin.mysql.snapshot-max-bytes or reduce data");
        }
      }

      List<Map<String, Object>> aiRows =
          jdbc.queryForList(
              "SELECT table_name, AUTO_INCREMENT FROM information_schema.tables"
                  + " WHERE table_schema = ? AND AUTO_INCREMENT IS NOT NULL",
              database);
      for (Map<String, Object> row : aiRows) {
        String table = (String) row.get("table_name");
        Object ai = row.get("AUTO_INCREMENT");
        if (table != null && ai != null) {
          autoIncrements.put(table, ((Number) ai).longValue());
        }
      }
    } catch (java.sql.SQLException | DataAccessException e) {
      log.error(
          "[mysql-driver] snapshot failed: slotId={}, database={}, tables={}",
          req.slotId(),
          database,
          tables.size(),
          e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    }

    MysqlSnapshot snap =
        new MysqlSnapshot(
            req.slotId(),
            database,
            insertOrder,
            tables,
            autoIncrements,
            null,
            new String(schemaDdlBytes, StandardCharsets.UTF_8));

    try {
      snapshotStore.save(ref, MysqlSnapshotCodec.encode(snap));
    } catch (SnapshotStoreException | InternalErrorException e) {
      log.error(
          "[mysql-driver] snapshot payload encode/save failed: slotId={}, ref={}",
          req.slotId(),
          ref,
          e);
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED, "snapshot payload encode/store failed, ref=" + ref, e);
    }
    log.info(
        "[mysql-driver] snapshot ok: slotId={}, database={}, ref={}, tables={}, bytes={}",
        req.slotId(),
        database,
        ref,
        tables.size(),
        totalBytes);
    return ref;
  }

  @SuppressWarnings({"PMD.UseTryWithResources", "PMD.CloseResource"})
  void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    final MysqlSnapshot snap = loadSnapshotPayload(snapshotRef);

    if (snap.schemaDdl() == null || snap.schemaDdl().isBlank()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "snapshot payload predates the mysqldump fidelity overhaul (no schema DDL) — same-namespace"
              + " rollback requires a fresh snapshot, ref="
              + snapshotRef);
    }

    String database =
        MysqlIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");

    JdbcTemplate jdbc = connections.jdbcFor(connections.requireShellInstance(req));
    DataSource dataSource =
        Objects.requireNonNull(
            jdbc.getDataSource(),
            "JdbcTemplate DataSource is null (instance connection not initialized?)");
    java.sql.Connection conn = null;
    try {
      conn = dataSource.getConnection();
      conn.setAutoCommit(false);
      restoreDataFace(conn, snap, database);
      conn.commit();
    } catch (java.sql.SQLException e) {
      rollbackQuietly(conn, req, database, snapshotRef);
      log.error(
          "[mysql-driver] restore failed: slotId={}, database={}, ref={}",
          req.slotId(),
          database,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    } finally {
      closeQuietly(conn, req, database, snapshotRef);
    }

    log.info(
        "[mysql-driver] restore ok: slotId={}, database={}, ref={}",
        req.slotId(),
        database,
        snapshotRef);
  }

  void restoreSameNamespace(SeedRequest req, String snapshotRef) {

  }

  @SuppressWarnings("PMD.CloseResource")
  void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    final MysqlSnapshot snap = loadSnapshotPayload(snapshotRef);
    String database =
        MysqlIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");

    if (snap.schemaDdl() == null || snap.schemaDdl().isBlank()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "snapshot payload predates the mysqldump fidelity overhaul (no schema DDL) — template"
              + " distribution requires a fresh snapshot, ref="
              + snapshotRef);
    }

    String rewritten =
        MysqlSnapshotDdlRewriter.rewrite(snap.schemaDdl(), snap.database(), database);
    List<String> statements = MysqlDumpScriptSplitter.split(rewritten);
    List<String> structure = new ArrayList<>(statements.size());
    List<String> triggers = new ArrayList<>();
    for (String statement : statements) {
      if (MysqlDumpScriptSplitter.isTriggerDefinition(statement)) {
        triggers.add(statement);
      } else {
        structure.add(statement);
      }
    }

    InstanceHandle instance = connections.requireShellInstance(req);
    java.sql.Connection conn = null;
    try {
      conn = adminConnections.connect(instance);
      conn.setAutoCommit(false);

      executeStructure(conn, database, structure);

      restoreDataFace(conn, snap, database);

      executeStatements(conn, triggers);
      conn.commit();
    } catch (java.sql.SQLException e) {
      rollbackQuietly(conn, req, database, snapshotRef);
      log.error(
          "[mysql-driver] cross restore failed: slotId={}, database={}, ref={}",
          req.slotId(),
          database,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    } finally {
      closeQuietly(conn, req, database, snapshotRef);
    }

    log.info(
        "[mysql-driver] cross restore ok: slotId={}, database={}, ref={}, structureStatements={},"
            + " triggerStatements={}",
        req.slotId(),
        database,
        snapshotRef,
        structure.size(),
        triggers.size());
  }

  void restoreCrossNamespace(SeedRequest req, String snapshotRef) {

  }

  private MysqlSnapshot loadSnapshotPayload(String snapshotRef) {
    try {
      return MysqlSnapshotCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "snapshot does not exist: " + snapshotRef);
    } catch (JacksonException | SnapshotStoreException | InternalErrorException e) {
      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED,
          "snapshot payload corrupt or unreadable, ref=" + snapshotRef,
          e);
    }
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Database name is validated by MysqlIdentifierValidator; statements originate from mysqldump "
              + "output of the slot's own database")
  private static void executeStructure(
      java.sql.Connection conn, String database, List<String> structure)
      throws java.sql.SQLException {
    try (java.sql.Statement stmt = conn.createStatement()) {
      stmt.execute("USE `" + database + "`");
      stmt.execute("SET FOREIGN_KEY_CHECKS=0");
      try {
        for (String statement : structure) {
          stmt.execute(statement);
        }
      } finally {
        stmt.execute("SET FOREIGN_KEY_CHECKS=1");
      }
    }
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification = "Statements originate from mysqldump output of the slot's own database")
  private static void executeStatements(java.sql.Connection conn, List<String> statements)
      throws java.sql.SQLException {
    try (java.sql.Statement stmt = conn.createStatement()) {
      for (String statement : statements) {
        stmt.execute(statement);
      }
    }
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Database/table/column names originate from information_schema of the slot's own database "
              + "(validated identifier); data face requires manual transaction semantics")
  private void restoreDataFace(java.sql.Connection conn, MysqlSnapshot snap, String database)
      throws java.sql.SQLException {
    try (java.sql.Statement stmt = conn.createStatement()) {
      stmt.execute("SET FOREIGN_KEY_CHECKS=0");
      try {

        for (int i = snap.insertOrder().size() - 1; i >= 0; i--) {
          guardSnapshotIdentifier(
              snap.insertOrder().get(i), SlotErrorCode.RESTORE_FAILED, "table name");
          stmt.execute("DELETE FROM `" + database + "`.`" + snap.insertOrder().get(i) + "`");
        }

        for (String table : snap.insertOrder()) {
          TableDump dump = snap.tables().get(table);
          if (dump == null) {

            throw new InternalErrorException(
                SlotErrorCode.RESTORE_FAILED,
                "insertOrder references missing dump, table=" + table);
          }
          insertBatch(conn, database, table, dump);
        }

        for (Map.Entry<String, Long> entry : snap.autoIncrements().entrySet()) {
          guardSnapshotIdentifier(entry.getKey(), SlotErrorCode.RESTORE_FAILED, "table name");
          stmt.execute(
              "ALTER TABLE `"
                  + database
                  + "`.`"
                  + entry.getKey()
                  + "` AUTO_INCREMENT = "
                  + entry.getValue());
        }
      } finally {

        stmt.execute("SET FOREIGN_KEY_CHECKS=1");
      }
    }
  }

  AcquireResult acquireWithSnapshot(
      MysqlSlotDriver driver, ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(driver, req, payload, snapshotRef);
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Database/table names originate from information_schema of the slot's own database (validated identifier), not user input")
  private static TableDump dumpTable(java.sql.Statement stmt, String database, String table)
      throws java.sql.SQLException {
    List<String> columns = new ArrayList<>();
    List<List<Object>> rows = new ArrayList<>();
    try (java.sql.ResultSet rs =
        stmt.executeQuery("SELECT * FROM `" + database + "`.`" + table + "`")) {
      java.sql.ResultSetMetaData meta = rs.getMetaData();
      int columnCount = meta.getColumnCount();
      for (int c = 1; c <= columnCount; c++) {

        guardSnapshotIdentifier(
            meta.getColumnLabel(c), SlotErrorCode.SNAPSHOT_FAILED, "column name");
        columns.add(meta.getColumnLabel(c));
      }
      while (rs.next()) {
        List<Object> row = new ArrayList<>(columnCount);
        for (int c = 1; c <= columnCount; c++) {
          row.add(rs.getObject(c));
        }
        rows.add(row);
      }
    }
    return new TableDump(columns, rows);
  }

  private static long estimateBytes(TableDump dump) {
    long bytes = 0L;
    for (List<Object> row : dump.rows()) {
      for (Object value : row) {
        if (value == null) {
          bytes += 16L;
        } else if (value instanceof byte[] binary) {
          bytes += binary.length;
        } else {
          bytes += String.valueOf(value).getBytes(StandardCharsets.UTF_8).length + 16L;
        }
      }
    }
    return bytes;
  }

  @SuppressFBWarnings(
      value = "SQL_PREPARED_STATEMENT_GENERATED_FROM_NONCONSTANT_STRING",
      justification =
          "Database/table names originate from information_schema of the slot's own database (validated identifier), not user input; values are bound via setObject")
  private static void insertBatch(
      java.sql.Connection conn, String database, String table, TableDump dump)
      throws java.sql.SQLException {
    if (dump.rows().isEmpty()) {
      return;
    }

    guardSnapshotIdentifier(database, SlotErrorCode.RESTORE_FAILED, "database name");
    guardSnapshotIdentifier(table, SlotErrorCode.RESTORE_FAILED, "table name");
    for (String column : dump.columns()) {
      guardSnapshotIdentifier(column, SlotErrorCode.RESTORE_FAILED, "column name");
    }

    int columnCount = dump.columns().size();
    int capacity = 64 + database.length() + table.length();
    for (String column : dump.columns()) {
      capacity += column.length() + 6;
    }
    StringBuilder sql = new StringBuilder(capacity);
    sql.append("INSERT INTO `").append(database).append("`.`").append(table).append("` (");
    for (int i = 0; i < columnCount; i++) {
      if (i > 0) {
        sql.append(',');
      }
      sql.append('`').append(dump.columns().get(i)).append('`');
    }
    sql.append(") VALUES (");
    for (int i = 0; i < columnCount; i++) {
      if (i > 0) {
        sql.append(',');
      }
      sql.append('?');
    }
    sql.append(')');
    try (java.sql.PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (List<Object> row : dump.rows()) {
        for (int c = 0; c < row.size(); c++) {
          ps.setObject(c + 1, row.get(c));
        }
        ps.addBatch();
      }
      ps.executeBatch();
    }
  }

  private List<String> topologicalSortByFk(
      JdbcTemplate jdbc, String database, List<String> tables) {
    Set<String> tableSet = new HashSet<>(tables);
    Map<String, Set<String>> parentsOf = initDependencyMap(tables);
    Map<String, Set<String>> childrenOf = initDependencyMap(tables);
    loadFkRelations(jdbc, database, tableSet, parentsOf, childrenOf);
    return kahnTopSort(database, tables, parentsOf, childrenOf);
  }

  private static Map<String, Set<String>> initDependencyMap(List<String> tables) {
    Map<String, Set<String>> map = new ConcurrentHashMap<>();
    for (String t : tables) {
      map.put(t, new HashSet<>());
    }
    return map;
  }

  private static void loadFkRelations(
      JdbcTemplate jdbc,
      String database,
      Set<String> tableSet,
      Map<String, Set<String>> parentsOf,
      Map<String, Set<String>> childrenOf) {

    List<Map<String, Object>> fkRows =
        jdbc.queryForList(
            "SELECT kcu.table_name AS child_table, kcu.referenced_table_name AS parent_table"
                + " FROM information_schema.referential_constraints rc"
                + " JOIN information_schema.key_column_usage kcu"
                + "   ON kcu.constraint_name = rc.constraint_name"
                + "  AND kcu.constraint_schema = rc.constraint_schema"
                + "  AND kcu.referenced_table_name IS NOT NULL"
                + " WHERE rc.constraint_schema = ? AND kcu.referenced_table_schema = ?",
            database,
            database);

    for (Map<String, Object> row : fkRows) {
      String child = (String) row.get("child_table");
      String parent = (String) row.get("parent_table");

      if (!tableSet.contains(child) || !tableSet.contains(parent)) {
        continue;
      }

      if (child.equals(parent)) {
        continue;
      }
      parentsOf.get(child).add(parent);
      childrenOf.get(parent).add(child);
    }
  }

  private static List<String> kahnTopSort(
      String database,
      List<String> tables,
      Map<String, Set<String>> parentsOf,
      Map<String, Set<String>> childrenOf) {
    NavigableSet<String> ready = new TreeSet<>();
    for (String t : tables) {
      if (parentsOf.get(t).isEmpty()) {
        ready.add(t);
      }
    }
    List<String> order = new ArrayList<>(tables.size());
    Set<String> processed = new HashSet<>();

    while (!ready.isEmpty()) {

      String table = ready.pollFirst();
      processed.add(table);
      order.add(table);
      for (String child : childrenOf.get(table)) {
        Set<String> parents = parentsOf.get(child);
        parents.remove(table);
        if (parents.isEmpty() && !processed.contains(child)) {
          ready.add(child);
        }
      }
    }

    if (order.size() != tables.size()) {

      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "FK cycle detected in database "
              + database
              + "; sorted "
              + order.size()
              + " of "
              + tables.size()
              + " tables");
    }
    return order;
  }

  private static void rollbackQuietly(
      java.sql.Connection conn, ShellRequest req, String database, String snapshotRef) {
    if (conn == null) {
      return;
    }
    try {
      conn.rollback();
    } catch (java.sql.SQLException rollbackEx) {
      log.warn(
          "[mysql-driver] restore rollback failed: slotId={}, database={}, ref={}",
          req.slotId(),
          database,
          snapshotRef,
          rollbackEx);
    }
  }

  private static void closeQuietly(
      java.sql.Connection conn, ShellRequest req, String database, String snapshotRef) {
    if (conn == null) {
      return;
    }
    try {
      conn.close();
    } catch (java.sql.SQLException closeEx) {
      log.warn(
          "[mysql-driver] restore connection close failed: slotId={}, database={}, ref={}",
          req.slotId(),
          database,
          snapshotRef,
          closeEx);
    }
  }

  static String guardSnapshotIdentifier(String name, SlotErrorCode code, String what) {
    if (!MysqlIdentifierValidator.isValidSnapshotIdentifier(name)) {
      throw new InternalErrorException(
          code,
          "mysql snapshot/restore rejects unsafe " + what + " (backtick/NUL/over-64): " + name);
    }
    return name;
  }
}
