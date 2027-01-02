/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.pg.PgIdentifierValidator;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.JacksonException;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
final class PgSnapshotManager {

  private static final String SNAPSHOT_REF_PREFIX = "pg-snap-";

  private final PgInstanceConnections connections;
  private final SnapshotStore snapshotStore;
  private final SchemaDdlSource schemaDdlSource;

  private final PostgresSlotDriver.SeedConnectionFactory slotConnections;

  PgSnapshotManager(
      PgInstanceConnections connections,
      SnapshotStore snapshotStore,
      SchemaDdlSource schemaDdlSource,
      PostgresSlotDriver.SeedConnectionFactory slotConnections) {

    this.connections = Objects.requireNonNull(connections, "connections");
    this.snapshotStore = Objects.requireNonNull(snapshotStore, "snapshotStore");
    this.schemaDdlSource = Objects.requireNonNull(schemaDdlSource, "schemaDdlSource");
    this.slotConnections = Objects.requireNonNull(slotConnections, "slotConnections");
  }

  static SchemaDdlSource defaultSchemaDdlSource(PgPluginProperties properties) {
    return (instance, schema, serverMajor, slotRole) ->
        new PgDumpClient(properties.getDumpBinary())
            .dumpSchema(instance, schema, serverMajor, slotRole);
  }

  @SuppressWarnings({
    "PMD.NcssCount",
    "PMD.UnusedLocalVariable"
  })
  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Role names are quoted and schema/sequence names pass PgIdentifierValidator before SQL assembly")
  String snapshot(ShellRequest req) {
    String schema = PgIdentifierValidator.validate(req.resourceName(), "resourceName");
    String slotRole = req.slotUsername();
    if (slotRole == null || slotRole.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, "slotUsername must not be blank");
    }
    if (slotRole.getBytes(StandardCharsets.UTF_8).length > 63) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "slotUsername must be at most 63 UTF-8 bytes when quoted");
    }
    String quotedSlotRole = "\"" + slotRole.replace("\"", "\"\"") + "\"";
    String ref = SNAPSHOT_REF_PREFIX + UUID.randomUUID();
    Map<String, String> tableDumps = new ConcurrentHashMap<>();
    Map<String, PgSequenceState> sequences = new ConcurrentHashMap<>();

    PgFkTopoPlanner.FkTopoPlan topoPlan;

    InstanceHandle instance = PgInstanceConnections.requireShellInstance(req);
    PgInstanceConnections.ConnectionLease lease = connections.leaseInstance(instance);
    try {
      JdbcTemplate jdbc = lease.jdbc();

      String schemaDdl = schemaDdlSource.dump(instance, schema, queryServerMajor(jdbc), slotRole);

      DataSource dataSource =
          Objects.requireNonNull(
              jdbc.getDataSource(),
              "JdbcTemplate DataSource is null (instance connection not initialized?)");
      try (Connection conn = dataSource.getConnection()) {
        boolean autoCommit = conn.getAutoCommit();

        try (SnapshotConnectionCleanup cleanup = new SnapshotConnectionCleanup(conn, autoCommit)) {
          conn.setAutoCommit(false);
          CopyManager copyManager = conn.unwrap(PGConnection.class).getCopyAPI();

          List<String> tables =
              jdbc.queryForList(
                  "SELECT c.relname FROM pg_class c"
                      + " JOIN pg_namespace n ON n.oid = c.relnamespace"
                      + " WHERE n.nspname = ? AND c.relkind = 'r'"
                      + " ORDER BY c.relname",
                  String.class,
                  schema);

          topoPlan = PgFkTopoPlanner.plan(jdbc, schema, tables);

          try (Statement statement = conn.createStatement()) {

            statement.execute("SET LOCAL ROLE " + quotedSlotRole);

            for (String table : tables) {

              PgIdentifierValidator.validate(table, "table");
              String qualifiedName = schema + "." + table;
              StringWriter writer = new StringWriter();
              copyManager.copyOut(
                  "COPY " + qualifiedName + " TO STDOUT WITH (FORMAT csv, HEADER)", writer);
              tableDumps.put(table, writer.toString());
            }

            List<String> seqNames =
                jdbc.queryForList(
                    "SELECT sequencename FROM pg_sequences WHERE schemaname = ? ORDER BY sequencename",
                    String.class,
                    schema);
            for (String seqName : seqNames) {
              PgIdentifierValidator.validate(seqName, "sequence");
              try (ResultSet rows =
                  statement.executeQuery(
                      "SELECT last_value, is_called FROM " + schema + "." + seqName)) {
                if (!rows.next()) {
                  throw new InternalErrorException(
                      SlotErrorCode.SNAPSHOT_FAILED,
                      "sequence query returned no row: " + schema + "." + seqName);
                }
                Object lastValue = rows.getObject("last_value");
                long value = lastValue == null ? 0L : ((Number) lastValue).longValue();
                Object calledValue = rows.getObject("is_called");
                boolean called =
                    calledValue instanceof Boolean b
                        ? b
                        : Boolean.parseBoolean(String.valueOf(calledValue));
                sequences.put(seqName, new PgSequenceState(value, called));
              }
            }
          }
        }
      } catch (SQLException | DataAccessException | IOException e) {
        logCleanupFailures(e, req, schema);
        log.error(
            "[pg-driver] snapshot failed, slotId={}, schema={}, tables={}, seqs={}",
            req.slotId(),
            schema,
            tableDumps.size(),
            sequences.size(),
            e);
        throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
      } catch (RuntimeException | Error e) {
        logCleanupFailures(e, req, schema);
        throw e;
      }

      PgSnapshot snap =
          new PgSnapshot(
              req.slotId(),
              schema,
              tableDumps,
              sequences,
              topoPlan.insertOrder(),
              schemaDdl,
              topoPlan.cycleBatches());

      try {
        snapshotStore.save(ref, PgSnapshotCodec.encode(snap));
      } catch (SnapshotStoreException e) {
        log.error(
            "[pg-driver] snapshot payload save failed, slotId={}, ref={}", req.slotId(), ref, e);
        throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
      }
      log.info(
          "[pg-driver] snapshot slotId={}, schema={}, ref={}, tables={}, seqs={}, ddlBytes={},"
              + " insertOrder={}, cycleBatches={}",
          req.slotId(),
          schema,
          ref,
          tableDumps.size(),
          sequences.size(),
          schemaDdl == null ? 0 : schemaDdl.length(),
          topoPlan.insertOrder(),
          topoPlan.cycleBatches() == null ? 0 : topoPlan.cycleBatches().size());
      return ref;
    } finally {
      lease.close();
    }
  }

  private static int queryServerMajor(JdbcTemplate jdbc) {
    Integer serverVersionNum =
        jdbc.queryForObject("SELECT current_setting('server_version_num')::int", Integer.class);
    if (serverVersionNum == null) {
      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED, "server_version_num query returned null");
    }
    return serverVersionNum / 10_000;
  }

  private PgSnapshot loadSnapshot(String snapshotRef) {
    try {
      return PgSnapshotCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED, "snapshot not found, ref=" + snapshotRef);
    } catch (JacksonException | IllegalStateException | SnapshotStoreException e) {

      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED,
          "snapshot payload corrupt or unreadable, ref=" + snapshotRef,
          e);
    }
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Sequence names are validated by PgIdentifierValidator; setval requires literal sequence values"
              + " and CREATE SEQUENCE IF NOT EXISTS cannot be parameterized")
  private static void applySequenceStates(Connection conn, String schema, PgSnapshot snap)
      throws SQLException {
    try (Statement stmt = conn.createStatement()) {
      for (String seqName : snap.sequences().keySet()) {
        PgIdentifierValidator.validate(seqName, "sequence");
        stmt.execute("CREATE SEQUENCE IF NOT EXISTS \"" + seqName + "\"");
      }
      for (Map.Entry<String, PgSequenceState> entry : snap.sequences().entrySet()) {
        String seqName = entry.getKey();
        PgIdentifierValidator.validate(seqName, "sequence");
        PgSequenceState state = entry.getValue();
        stmt.execute(
            "SELECT setval('"
                + schema
                + "."
                + seqName
                + "', "
                + state.lastValue()
                + ", "
                + state.isCalled()
                + ")");
      }
    }
  }

  static List<String> dataLoadTriggerToggleStatements(
      String schema, List<String> tables, boolean enable) {
    String action = enable ? "ENABLE" : "DISABLE";
    List<String> statements = new ArrayList<>(tables.size());
    for (String table : tables) {

      PgIdentifierValidator.validate(table, "table");
      statements.add(
          "ALTER TABLE \"" + schema + "\".\"" + table + "\" " + action + " TRIGGER USER");
    }
    return statements;
  }

  static List<String> materializedViewRefreshStatements(String schema, List<String> views) {
    List<String> statements = new ArrayList<>(views.size());
    for (String view : views) {

      PgIdentifierValidator.validate(view, "materialized view");
      statements.add("REFRESH MATERIALIZED VIEW \"" + schema + "\".\"" + view + "\"");
    }
    return statements;
  }

  private static List<String> listMaterializedViews(Connection conn, String schema)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT c.relname FROM pg_class c"
                + " JOIN pg_namespace n ON n.oid = c.relnamespace"
                + " WHERE n.nspname = ? AND c.relkind = 'm'"
                + " ORDER BY c.relname")) {
      ps.setString(1, schema);
      try (ResultSet rs = ps.executeQuery()) {
        List<String> views = new ArrayList<>();
        while (rs.next()) {
          views.add(rs.getString(1));
        }
        return views;
      }
    }
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Statements are built by dataLoadTriggerToggleStatements/materializedViewRefreshStatements"
              + " whose identifiers are validated by PgIdentifierValidator")
  private static void executeAll(Connection conn, List<String> statements) throws SQLException {
    try (Statement stmt = conn.createStatement()) {
      for (String sql : statements) {
        stmt.execute(sql);
      }
    }
  }

  void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    String schema = PgIdentifierValidator.validate(req.resourceName(), "resourceName");
    PgSnapshot snap = loadSnapshot(snapshotRef);

    restoreInSlotTransaction(
        req, schema, snapshotRef, snap, conn -> truncatePrelude(schema, snap, conn));

    log.info("[pg-driver] restore slotId={}, schema={}, ref={}", req.slotId(), schema, snapshotRef);
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Schema/table names are validated by PgIdentifierValidator; SET search_path and TRUNCATE"
              + " cannot be parameterized (PG identifiers do not accept ? binding) — same trust"
              + " decision as the pre-refactor restore (see PostgresSlotDriver history)")
  private static void truncatePrelude(String schema, PgSnapshot snap, Connection conn)
      throws SQLException {

    try (Statement stmt = conn.createStatement()) {
      stmt.execute("SET search_path TO \"" + schema + "\"");
    }

    try (Statement stmt = conn.createStatement()) {
      for (int i = snap.insertOrder().size() - 1; i >= 0; i--) {
        String table = snap.insertOrder().get(i);

        PgIdentifierValidator.validate(table, "table");
        String qualifiedName = schema + "." + table;
        stmt.execute("TRUNCATE TABLE " + qualifiedName + " CASCADE");
      }
    }
  }

  void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    String schema = PgIdentifierValidator.validate(req.resourceName(), "resourceName");
    PgSnapshot snap = loadSnapshot(snapshotRef);

    if (snap.schemaDdl() == null || snap.schemaDdl().isBlank()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "snapshot payload is pre-pg_dump format (no schema DDL in payload), template distribution"
              + " requires re-snapshot: ref="
              + snapshotRef);
    }
    String rewrittenDdl = PgSchemaDdlRewriter.rewrite(snap.schemaDdl(), snap.schema(), schema);

    restoreInSlotTransaction(
        req,
        schema,
        snapshotRef,
        snap,
        conn -> searchPathAndDdlPrelude(schema, rewrittenDdl, conn));

    log.info(
        "[pg-driver] cross restore ok: slotId={}, sourceSchema={}, targetSchema={}, ref={},"
            + " ddlBytes={}",
        req.slotId(),
        snap.schema(),
        schema,
        snapshotRef,
        snap.schemaDdl().length());
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Schema name is validated by PgIdentifierValidator; DDL text is pg_dump server-generated"
              + " output rewritten by PgSchemaDdlRewriter; SET search_path and DDL cannot be"
              + " parameterized (PG identifiers do not accept ? binding) — same trust decision as"
              + " the pre-refactor restore (see PostgresSlotDriver history)")
  private static void searchPathAndDdlPrelude(String schema, String rewrittenDdl, Connection conn)
      throws SQLException {

    try (Statement stmt = conn.createStatement()) {
      stmt.execute("SET search_path TO \"" + schema + "\", public");
    }

    try (Statement ddlStmt = conn.createStatement()) {
      ddlStmt.execute(rewrittenDdl);
    }
  }

  @FunctionalInterface
  private interface RestorePrelude {

    void run(Connection conn) throws SQLException;
  }

  private void restoreInSlotTransaction(
      SeedRequest req, String schema, String snapshotRef, PgSnapshot snap, RestorePrelude prelude) {
    Connection conn = null;
    try {
      conn = slotConnections.connect(req);
      conn.setAutoCommit(false);
      CopyManager copyManager = conn.unwrap(PGConnection.class).getCopyAPI();

      prelude.run(conn);

      executeAll(conn, dataLoadTriggerToggleStatements(schema, snap.insertOrder(), false));

      PgSnapshotDataLoader.copyInAllTables(conn, copyManager, schema, snap);

      List<String> reverseOrder = new ArrayList<>(snap.insertOrder());
      Collections.reverse(reverseOrder);
      executeAll(conn, dataLoadTriggerToggleStatements(schema, reverseOrder, true));

      List<String> views = listMaterializedViews(conn, schema);
      if (!views.isEmpty()) {
        executeAll(conn, materializedViewRefreshStatements(schema, views));
        log.info(
            "[pg-driver] restore refreshed materialized views: slotId={}, schema={}, count={}",
            req.slotId(),
            schema,
            views.size());
      }

      applySequenceStates(conn, schema, snap);

      conn.commit();
    } catch (SQLException | IOException e) {
      if (conn != null) {
        try {
          conn.rollback();
        } catch (SQLException rollbackEx) {
          log.warn(
              "[pg-driver] restore rollback failed, slotId={}, schema={}, ref={}",
              req.slotId(),
              schema,
              snapshotRef,
              rollbackEx);
        }
      }
      log.error(
          "[pg-driver] restore failed, slotId={}, schema={}, ref={}",
          req.slotId(),
          schema,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    } finally {
      if (conn != null) {
        try {
          conn.close();
        } catch (SQLException closeEx) {
          log.warn(
              "[pg-driver] restore connection close failed, slotId={}, schema={}, ref={}",
              req.slotId(),
              schema,
              snapshotRef,
              closeEx);
        }
      }
    }
  }

  private static void logCleanupFailures(Throwable failure, ShellRequest req, String schema) {
    for (Throwable suppressed : failure.getSuppressed()) {
      if (suppressed instanceof InternalErrorException
          && suppressed.getCause() instanceof SQLException) {
        log.warn(
            "[pg-driver] snapshot cleanup failed after body failure, slotId={}, schema={}",
            req.slotId(),
            schema,
            suppressed);
      }
    }
  }

  private static final class SnapshotConnectionCleanup implements AutoCloseable {
    private final Connection connection;
    private final boolean autoCommit;

    private SnapshotConnectionCleanup(Connection connection, boolean autoCommit) {
      this.connection = connection;
      this.autoCommit = autoCommit;
    }

    @Override
    public void close() {
      SQLException failure = null;
      try {
        connection.rollback();
      } catch (SQLException e) {
        failure = e;
      }
      try {
        connection.setAutoCommit(autoCommit);
      } catch (SQLException e) {
        if (failure == null) {
          failure = e;
        } else {
          failure.addSuppressed(e);
        }
      }
      if (failure != null) {
        throw new InternalErrorException(
            SlotErrorCode.SNAPSHOT_FAILED, "snapshot connection cleanup failed", failure);
      }
    }
  }
}
