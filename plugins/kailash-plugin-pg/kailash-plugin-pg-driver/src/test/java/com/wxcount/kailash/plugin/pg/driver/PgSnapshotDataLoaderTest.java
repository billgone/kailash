/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.IOException;
import java.io.Reader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.postgresql.copy.CopyManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PgSnapshotDataLoaderTest {

  private static final String SCHEMA = "tenant_loader";

  private static final String COPY_SQL =
      "COPY " + SCHEMA + ".%s FROM STDIN WITH (FORMAT csv, HEADER)";

  private static final String EXISTS_SQL =
      "SELECT EXISTS (SELECT 1 FROM pg_constraint"
          + " WHERE conrelid = to_regclass(?) AND conname = ?)";

  private final Connection conn = mock(Connection.class);

  private final CopyManager copyManager = mock(CopyManager.class);

  private final List<String> copySql = new ArrayList<>();

  private final List<String> copyCsv = new ArrayList<>();

  @BeforeEach
  void recordCopyInCalls() throws SQLException, IOException {
    doAnswer(
            invocation -> {
              copySql.add(invocation.getArgument(0));
              copyCsv.add(readAll(invocation.getArgument(1)));
              return 1L;
            })
        .when(copyManager)
        .copyIn(anyString(), any(Reader.class));
  }

  @Test
  void copyInAllTables_acyclicSchema_copiesEachTableInInsertOrder()
      throws SQLException, IOException {
    PgSnapshot snap =
        new PgSnapshot(
            "s-loader-acyclic",
            SCHEMA,
            Map.of("t_a", "id\n1\n", "t_b", "id\n2\n"),
            Map.of(),
            List.of("t_b", "t_a"),
            null,
            null);

    PgSnapshotDataLoader.copyInAllTables(conn, copyManager, SCHEMA, snap);

    assertThat(copySql).containsExactly(COPY_SQL.formatted("t_b"), COPY_SQL.formatted("t_a"));
    assertThat(copyCsv).containsExactly("id\n2\n", "id\n1\n");
    verify(conn, never()).createStatement();

    verify(conn, never()).prepareStatement( anyString());

  }

  @Test
  void copyInAllTables_cycleBatchDeferrable_setsConstraintsAroundBatchCopyIn()
      throws SQLException, IOException {
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    FkCycleBatch batch =
        new FkCycleBatch(
            List.of("t_a", "t_b"),
            true,
            List.of(
                new FkConstraint("t_a", "t_a_b_fkey", "FOREIGN KEY (b_id) REFERENCES t_b(id)")));
    PgSnapshot snap =
        new PgSnapshot(
            "s-loader-cyc-def",
            SCHEMA,
            Map.of("t_x", "id\n9\n", "t_a", "id\n1\n", "t_b", "id\n2\n", "t_y", "id\n8\n"),
            Map.of(),
            List.of("t_x", "t_a", "t_b", "t_y"),
            null,
            List.of(batch));

    PgSnapshotDataLoader.copyInAllTables(conn, copyManager, SCHEMA, snap);

    InOrder order = inOrder(copyManager, stmt);
    order.verify(copyManager).copyIn(eq(COPY_SQL.formatted("t_x")), any(Reader.class));
    order.verify(stmt).execute("SET CONSTRAINTS ALL DEFERRED");
    order.verify(copyManager).copyIn(eq(COPY_SQL.formatted("t_a")), any(Reader.class));
    order.verify(copyManager).copyIn(eq(COPY_SQL.formatted("t_b")), any(Reader.class));
    order.verify(stmt).execute("SET CONSTRAINTS ALL IMMEDIATE");
    order.verify(copyManager).copyIn(eq(COPY_SQL.formatted("t_y")), any(Reader.class));

    verify(stmt, never()).execute(contains("DROP CONSTRAINT"));
    verify(stmt, never()).execute(contains("ADD CONSTRAINT"));

    verify(conn, never()).prepareStatement( anyString());

  }

  @Test
  void copyInAllTables_cycleBatchNonDeferrable_dropsThenReadds() throws SQLException, IOException {
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    PreparedStatement existsPs = mock(PreparedStatement.class);
    ResultSet existsRs = mock(ResultSet.class);
    when(conn.prepareStatement(EXISTS_SQL)).thenReturn(existsPs);
    when(existsPs.executeQuery()).thenReturn(existsRs);
    when(existsRs.next()).thenReturn(true);
    when(existsRs.getBoolean(1)).thenReturn(true);
    FkCycleBatch batch =
        new FkCycleBatch(
            List.of("t_a", "t_b"),
            false,
            List.of(
                new FkConstraint("t_a", "t_a_b_fkey", "FOREIGN KEY (b_id) REFERENCES t_b(id)"),
                new FkConstraint("t_b", "t_b_a_fkey", "FOREIGN KEY (a_id) REFERENCES t_a(id)")));
    PgSnapshot snap =
        new PgSnapshot(
            "s-loader-cyc-nd",
            SCHEMA,
            Map.of("t_a", "id\n1\n", "t_b", "id\n2\n"),
            Map.of(),
            List.of("t_a", "t_b"),
            null,
            List.of(batch));

    PgSnapshotDataLoader.copyInAllTables(conn, copyManager, SCHEMA, snap);

    InOrder order = inOrder(stmt, copyManager);
    order.verify(stmt).execute("ALTER TABLE \"t_a\" DROP CONSTRAINT \"t_a_b_fkey\"");
    order.verify(stmt).execute("ALTER TABLE \"t_b\" DROP CONSTRAINT \"t_b_a_fkey\"");
    order.verify(copyManager).copyIn(eq(COPY_SQL.formatted("t_a")), any(Reader.class));
    order.verify(copyManager).copyIn(eq(COPY_SQL.formatted("t_b")), any(Reader.class));
    order
        .verify(stmt)
        .execute(
            "ALTER TABLE \"t_a\" ADD CONSTRAINT \"t_a_b_fkey\""
                + " FOREIGN KEY (b_id) REFERENCES t_b(id)");
    order
        .verify(stmt)
        .execute(
            "ALTER TABLE \"t_b\" ADD CONSTRAINT \"t_b_a_fkey\""
                + " FOREIGN KEY (a_id) REFERENCES t_a(id)");

    verify(existsPs).setString(1, "t_a");
    verify(existsPs).setString(2, "t_a_b_fkey");
    verify(existsPs).setString(1, "t_b");
    verify(existsPs).setString(2, "t_b_a_fkey");

    verify(stmt, never()).execute(contains("SET CONSTRAINTS"));
  }

  @Test
  void copyInAllTables_insertOrderReferencesMissingDump_throwsRestoreFailed()
      throws SQLException, IOException {
    PgSnapshot snap =
        new PgSnapshot(
            "s-loader-miss",
            SCHEMA,
            Map.of("t_a", "id\n1\n"),
            Map.of(),
            List.of("t_a", "t_ghost"),
            null,
            null);

    assertThatThrownBy(() -> PgSnapshotDataLoader.copyInAllTables(conn, copyManager, SCHEMA, snap))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("insertOrder references missing dump")
        .hasMessageContaining("t_ghost")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    assertThat(copySql).containsExactly(COPY_SQL.formatted("t_a"));
  }

  @Test
  void copyInAllTables_cycleBatchNotContiguousWithInsertOrder_throwsRestoreFailed()
      throws SQLException, IOException {
    FkCycleBatch batch =
        new FkCycleBatch(
            List.of("t_a", "t_b"),
            true,
            List.of(new FkConstraint("t_a", "c_ab", "FOREIGN KEY (b_id) REFERENCES t_b(id)")));
    PgSnapshot snap =
        new PgSnapshot(
            "s-loader-mism",
            SCHEMA,
            Map.of("t_b", "id\n2\n", "t_c", "id\n3\n"),
            Map.of(),
            List.of("t_b", "t_c"),
            null,
            List.of(batch));

    assertThatThrownBy(() -> PgSnapshotDataLoader.copyInAllTables(conn, copyManager, SCHEMA, snap))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("cycle batch tables do not match insertOrder")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    verify(copyManager, never()).copyIn( anyString(), any(Reader.class));

  }

  private static String readAll(Reader reader) throws IOException {
    StringBuilder text = new StringBuilder();
    char[] buffer = new char[512];
    int read;
    while ((read = reader.read(buffer)) != -1) {
      text.append(buffer, 0, read);
    }
    return text.toString();
  }
}
