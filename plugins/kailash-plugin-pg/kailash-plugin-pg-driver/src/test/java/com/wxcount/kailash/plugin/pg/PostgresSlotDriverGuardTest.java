/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.pg.driver.FkConstraint;
import com.wxcount.kailash.plugin.pg.driver.FkCycleBatch;
import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
import com.wxcount.kailash.plugin.pg.driver.PgSequenceState;
import com.wxcount.kailash.plugin.pg.driver.PgSnapshot;
import com.wxcount.kailash.plugin.pg.driver.PgSnapshotCodec;
import com.wxcount.kailash.plugin.pg.driver.PostgresSlotDriver;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresSlotDriverGuardTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(PostgresSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";

  private static final String DERIVED_HEX = "aaaabbbb";

  private static final String INSTANCE_NAME = "ut-pg";

  private static final String DATABASE = "kailash";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "postgresql",
          "18",
          "jdbc:postgresql://ut:5432/" + DATABASE,
          null,
          new SlotCredentials("kailash", "kailash", null),
          Map.of());

  private static final InstanceDescriptor INSTANCE =
      new InstanceDescriptor(
          INSTANCE_NAME,
          "postgresql",
          "18",
          "jdbc:postgresql://ut:5432/" + DATABASE,
          null,
          true,
          0L,
          1,
          null);

  private static final String TABLES_SQL =
      "SELECT c.relname FROM pg_class c"
          + " JOIN pg_namespace n ON n.oid = c.relnamespace"
          + " WHERE n.nspname = ? AND c.relkind = 'r'"
          + " ORDER BY c.relname";

  private static final String SEQUENCES_SQL =
      "SELECT sequencename FROM pg_sequences WHERE schemaname = ? ORDER BY sequencename";

  private static final String FK_SQL =
      "SELECT"
          + " child_c.relname AS child_table,"
          + " parent_c.relname AS parent_table,"
          + " con.conname AS constraint_name,"
          + " con.condeferrable AS is_deferrable,"
          + " pg_catalog.pg_get_constraintdef(con.oid) AS constraint_def"
          + " FROM pg_catalog.pg_constraint con"
          + " JOIN pg_catalog.pg_class child_c ON child_c.oid = con.conrelid"
          + " JOIN pg_catalog.pg_class parent_c ON parent_c.oid = con.confrelid"
          + " WHERE con.contype = 'f' AND child_c.relnamespace = to_regnamespace(?)";

  private JdbcTemplate jdbc;
  private InstanceCatalog catalog;

  private InMemorySnapshotStore store;

  private PostgresSlotDriver driver;
  private SimpleMeterRegistry meterRegistry;

  private void stubBackendsGone() {
    when(jdbc.queryForList(
            eq("SELECT pid FROM pg_stat_activity WHERE usename = ?"), eq(Long.class), anyString()))
        .thenReturn(List.of());
    when(jdbc.queryForObject(
            eq("SELECT count(*) FROM pg_stat_activity WHERE usename = ?"),
            eq(Long.class),
            anyString()))
        .thenReturn(0L);
  }

  private void stubRoleExists() {
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), anyString()))
        .thenReturn(List.of("ku_role"));
  }

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    stubBackendsGone();
    when(jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn(DATABASE);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("postgresql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    store = new InMemorySnapshotStore();
    meterRegistry = new SimpleMeterRegistry();

    when(jdbc.queryForObject("SELECT current_setting('server_version_num')::int", Integer.class))
        .thenReturn(180004);
    driver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new PgPluginProperties(),
            store,
            handle -> jdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected in this test");
            },
            (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
            meterRegistry);
  }

  @Test
  void deprovision_slotWithoutBoundInstance_throwsIllegalState() {
    Slot legacySlot =
        new Slot(
            SLOT_ID,
            "postgresql",
            "kg_" + DERIVED_HEX + "_it_x",
            null,
            null,
            new SlotCredentials("u1", "p1", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(
            () ->
                driver.deprovision(
                    new ShellRequest(
                        legacySlot.slotId(),
                        legacySlot.resourceName(),
                        "u1",
                        new ShellSpec(null, null, null, null, null, null),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_slotWithoutBoundInstance_throwsIllegalState() {
    Slot legacySlot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        legacySlot.slotId(),
                        legacySlot.resourceName(),
                        null,
                        PgSpecTranslator.toShellSpec(
                            new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null)),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void pooledDeprovisionWithoutRoleFailsFastAndLifecycleLoggingAllowsNoInstance() {
    ShellRequest request =
        new ShellRequest(
            SLOT_ID,
            "kg_old",
            null,
            null,
            null,
            null,
            null,
            null,
            com.wxcount.kailash.sdk.dto.PoolAction.REVOKE,
            "pool-1",
            0L,
            1L,
            null,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> driver.deprovisionPool(request))
        .isInstanceOf(com.wxcount.common.exception.SystemException.class)
        .hasMessageContaining("cannot locate current role");

    ShellRequest instanceless = new ShellRequest(SLOT_ID, "kg_old", "role", null, null);
    org.springframework.test.util.ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "ACQUIRE", instanceless, "kg_old", "SUCCESS", 1L, null);
    SeedRequest instancelessSeed = new SeedRequest(SLOT_ID, "kg_old", null, null, null, null);
    org.springframework.test.util.ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "PROVISION", instancelessSeed, "SUCCESS", 1L, null);
  }

  @Test
  void pooledAcquire_rejectsInvalidShellAndIncompletePoolIdentity() {
    ShellRequest invalidShell =
        new ShellRequest(
            SLOT_ID,
            "placeholder",
            null,
            new ShellSpec("app", false, null, null, false, null),
            INSTANCE_HANDLE,
            null,
            null,
            null,
            null,
            "pool-resource",
            0L,
            1L,
            "kg_next",
            "next_role",
            "next_secret",
            null,
            null);
    assertThatThrownBy(() -> driver.acquire(invalidShell))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requires precreateResource=true");

    ShellRequest incompleteIdentity =
        new ShellRequest(
            SLOT_ID,
            "placeholder",
            null,
            new ShellSpec("app", true, null, null, false, null),
            INSTANCE_HANDLE,
            null,
            null,
            null,
            null,
            "pool-resource",
            null,
            1L,
            "kg_next",
            "next_role",
            "next_secret",
            null,
            null);
    assertThatThrownBy(() -> driver.acquire(incompleteIdentity))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requires generation, positive attempt");
  }

  @Test
  void pooledDeprovision_rejectsMissingActionGenerationAndRecycleIdentity() {
    assertThatThrownBy(
            () -> driver.deprovisionPool(pooledDeprovisionRequest(null, 0L, 1L, null, null, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requires poolAction");
    assertThatThrownBy(
            () ->
                driver.deprovisionPool(
                    pooledDeprovisionRequest(PoolAction.REVOKE, null, 1L, null, null, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requires non-negative generation");
    assertThatThrownBy(
            () ->
                driver.deprovisionPool(
                    pooledDeprovisionRequest(PoolAction.RECYCLE, 0L, 1L, null, null, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("RECYCLE requires the complete next-generation identity");
  }

  private static ShellRequest pooledDeprovisionRequest(
      PoolAction action,
      Long generation,
      Long attempt,
      String nextSchema,
      String nextRole,
      String nextPassword) {
    return new ShellRequest(
        SLOT_ID,
        "kg_old",
        "role",
        null,
        INSTANCE_HANDLE,
        null,
        null,
        null,
        action,
        "pool-1",
        generation,
        attempt,
        nextSchema,
        nextRole,
        nextPassword,
        null,
        null);
  }

  @Test
  void pooledAcquire_selfCheckFailurePreventsSuccessfulReturn() {
    ShellRequest request =
        new ShellRequest(
            SLOT_ID,
            "placeholder",
            null,
            new ShellSpec("app", true, null, null, false, null),
            INSTANCE_HANDLE,
            null,
            null,
            null,
            null,
            "pool-resource",
            0L,
            1L,
            "kg_next",
            "next_role",
            "next_secret",
            null,
            null);

    assertThatThrownBy(() -> driver.acquire(request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("poolEndpoint");
    verify(jdbc, atLeastOnce()).execute(any(ConnectionCallback.class));
  }

  @Test
  void provision_seedSqlFails_throwsWithoutDriverSideCleanup() throws SQLException {
    AcquireResult out =
        driver.acquire(
            shell(
                newSlot(SLOT_ID, "placeholder"),
                new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null)));
    Slot provisioned = provisionedSlot(out);
    Connection conn = stubDataSourceChain();
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    String sensitiveSql = "INSERT INTO secrets VALUES ('sensitive-seed-text')";
    doThrow(new SQLException("seed boom " + sensitiveSql)).when(stmt).execute(anyString());

    PostgresSlotDriver seedConnDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new PgPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn,
            meterRegistry);

    ch.qos.logback.classic.Logger logger =
        (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(PostgresSlotDriver.class);
    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logs =
        new ch.qos.logback.core.read.ListAppender<>();
    logs.start();
    logger.addAppender(logs);
    try {
      assertThatThrownBy(
              () ->
                  seedConnDriver.provision(
                      seedReq(provisioned),
                      PgSpecTranslator.toSeedPayload(new PgSeedSpec(List.of(sensitiveSql)))))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("SQLSTATE=")
          .hasMessageNotContaining(sensitiveSql);
    } finally {
      logger.detachAppender(logs);
      logs.stop();
    }
    assertThat(logs.list)
        .noneSatisfy(event -> assertThat(event.getFormattedMessage()).contains(sensitiveSql));

    verify(jdbc, never()).execute(startsWith("DROP SCHEMA"));
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  @Test
  void provision_seedSqlFails_selfCleanupAlsoFails_warnsAndThrowsOriginal() throws SQLException {
    Slot slot =
        provisionedSlot(
            SLOT_ID, "kg_" + DERIVED_HEX + "_it_x", new SlotCredentials("u1", "p1", null));
    Connection conn = stubDataSourceChain();
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    doThrow(new SQLException("seed boom")).when(stmt).execute(anyString());
    doThrow(new DataAccessException("drop boom") {}).when(jdbc).execute(startsWith("DROP SCHEMA"));
    PostgresSlotDriver seedConnDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new PgPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn,
            meterRegistry);

    assertThatThrownBy(
            () ->
                seedConnDriver.provision(
                    seedReq(slot),
                    PgSpecTranslator.toSeedPayload(
                        new PgSeedSpec(List.of("INSERT INTO t VALUES (1)")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SQLSTATE=");

    verify(jdbc, never()).execute("DROP SCHEMA IF EXISTS \"kg_" + DERIVED_HEX + "_it_x\" CASCADE");
  }

  @Test
  void deprovision_lastSlot_dropRoleFails_throwsDeprovisionFailed() {
    AcquireResult out =
        driver.acquire(
            shell(
                newSlot(SLOT_ID, "placeholder"),
                new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null)));

    stubRoleExists();

    doReturn(null)
        .doThrow(new DataAccessException("revoke boom") {})
        .when(jdbc)
        .execute(any(ConnectionCallback.class));

    assertThatThrownBy(() -> driver.deprovision(shell(provisionedSlot(out))))
        .isInstanceOf(InternalErrorException.class);
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  @Test
  void deprovision_restartRecovery_dropRoleFails_throwsDeprovisionFailed() {

    Slot slot =
        provisionedSlot(
            SLOT_ID, "kg_" + DERIVED_HEX + "_it_x", new SlotCredentials("ku_x", "pw", null));

    stubRoleExists();

    doReturn(null)
        .doThrow(new DataAccessException("revoke boom") {})
        .when(jdbc)
        .execute(any(ConnectionCallback.class));

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  @Test
  void acquire_batchExecuteFails_beforeResourcesConfirmed_doesNotDropResources() {
    doThrow(new DataAccessException("drop boom") {})
        .when(jdbc)
        .execute(any(ConnectionCallback.class));
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(slot, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null))))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, never()).execute(startsWith("DROP SCHEMA"));
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  @Test
  void acquire_roleAndSchemaCollideOnWindow0_advancesToWindow1() {

    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), anyString()))
        .thenReturn(List.of("ku_collide"))
        .thenReturn(List.of());

    DataAccessException dupSchema =
        new DuplicateKeyException("dup", new java.sql.SQLException("relation exists", "42P06", 0));
    when(jdbc.execute(any(ConnectionCallback.class))).thenThrow(dupSchema).thenReturn(null);

    AcquireResult out =
        driver.acquire(
            shell(
                newSlot(SLOT_ID, "placeholder"),
                new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null)));

    assertThat(out.credentials().username()).isEqualTo("ku_ccccdddd");
    assertThat(out.resourceName()).isEqualTo("kg_ccccdddd_it_x");
    verify(jdbc, times(2)).execute(any(ConnectionCallback.class));
  }

  @Test
  void snapshot_tableListingFails_throwsSnapshotFailed() throws SQLException {
    stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-snap-err", "tenant_snap_err", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_err"))
        .thenThrow(new DataAccessException("list boom") {});

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void snapshot_setLocalRoleFails_rollsBackAndRestoresAutoCommit()
      throws SQLException, IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-snap-role-fail", "tenant_snap_role", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_role")).thenReturn(List.of());
    when(snapshotStatement.execute("SET LOCAL ROLE \"u1\""))
        .thenThrow(new SQLException("role denied"));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    verify(conn).setAutoCommit(false);
    verify(conn).rollback();
    verify(conn).setAutoCommit(true);
    verify(copyManager, never()).copyOut(anyString(), any(java.io.Writer.class));
  }

  @Test
  void snapshot_copyFailureAndRollbackFailure_keepsBodyExceptionAndRestoresAutoCommit()
      throws SQLException, IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-snap-copy-cleanup",
            "tenant_snap_copy_cleanup",
            new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_copy_cleanup"))
        .thenReturn(List.of("t"));
    doThrow(new IOException("copy boom"))
        .when(copyManager)
        .copyOut(anyString(), any(java.io.Writer.class));
    doThrow(new SQLException("rollback boom")).when(conn).rollback();

    Throwable thrown = catchThrowable(() -> driver.snapshot(shell(slot)));

    assertThat(thrown)
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(IOException.class);
    Throwable bodyFailure = thrown.getCause();
    assertThat(bodyFailure).isNotNull();
    assertThat(bodyFailure.getSuppressed()).hasSize(1);
    assertThat(bodyFailure.getSuppressed()[0]).hasMessageContaining("cleanup failed");
    assertThat(bodyFailure.getSuppressed()[0].getCause()).hasMessageContaining("rollback boom");
    verify(conn).setAutoCommit(true);
  }

  @Test
  void snapshot_cleanupFailureWithoutBodyFailure_propagatesAndRestoresAutoCommit()
      throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-snap-cleanup-only",
            "tenant_snap_cleanup_only",
            new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_cleanup_only"))
        .thenReturn(List.of());
    doThrow(new SQLException("rollback boom")).when(conn).rollback();

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SQLException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    verify(conn).rollback();
    verify(conn).setAutoCommit(true);
  }

  @ParameterizedTest
  @MethodSource("legalQuotedSlotRoles")
  void snapshot_acceptsQuotedSlotRoleNames(String role, String quotedRole) throws SQLException {
    stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-snap-legal-role", "tenant_snap_legal_role", new SlotCredentials(role, "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_legal_role"))
        .thenReturn(List.of());

    driver.snapshot(shell(slot));

    verify(snapshotStatement).execute("SET LOCAL ROLE " + quotedRole);
  }

  static Stream<Arguments> legalQuotedSlotRoles() {
    return Stream.of(
        Arguments.of("user-name", "\"user-name\""),
        Arguments.of("user name", "\"user name\""),
        Arguments.of("user\"name", "\"user\"\"name\""),
        Arguments.of("a".repeat(63), "\"" + "a".repeat(63) + "\""),
        Arguments.of("用".repeat(21), "\"" + "用".repeat(21) + "\""));
  }

  @ParameterizedTest
  @MethodSource("invalidSlotRoles")
  void snapshot_invalidSlotUsername_failsBeforeTouchingDatabase(String role) {
    Slot slot =
        provisionedSlot(
            "s-snap-bad-role", "tenant_snap_bad_role", new SlotCredentials(role, "p1", null));

    assertThatThrownBy(() -> driver.snapshot(shell(slot))).isInstanceOf(BadRequestException.class);
    verify(jdbc, never()).getDataSource();
  }

  static Stream<String> invalidSlotRoles() {
    return Stream.of("", "a".repeat(64), "用".repeat(22));
  }

  @Test
  void snapshot_bidiFkCycle_succeedsAndPlansCycleBatch() throws SQLException {
    stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-snap-cyc", "tenant_snap_cyc", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_cyc"))
        .thenReturn(List.of("t_a", "t_b"));
    when(jdbc.queryForList(FK_SQL, "tenant_snap_cyc"))
        .thenReturn(
            List.of(
                Map.of(
                    "child_table", "t_a",
                    "parent_table", "t_b",
                    "constraint_name", "t_a_b_id_fkey",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def",
                        "FOREIGN KEY (b_id) REFERENCES t_b(id) DEFERRABLE INITIALLY DEFERRED"),
                Map.of(
                    "child_table", "t_b",
                    "parent_table", "t_a",
                    "constraint_name", "t_b_a_id_fkey",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def",
                        "FOREIGN KEY (a_id) REFERENCES t_a(id) DEFERRABLE INITIALLY DEFERRED")));

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("pg-snap-");
    PgSnapshot snap = PgSnapshotCodec.decode(store.load(ref));

    assertThat(snap.insertOrder()).containsExactly("t_a", "t_b");
    assertThat(snap.cycleBatches()).hasSize(1);
    FkCycleBatch batch = snap.cycleBatches().get(0);
    assertThat(batch.tables()).containsExactly("t_a", "t_b");
    assertThat(batch.constraintsDeferrable()).isTrue();
    assertThat(batch.constraints())
        .containsExactlyInAnyOrder(
            new FkConstraint(
                "t_a",
                "t_a_b_id_fkey",
                "FOREIGN KEY (b_id) REFERENCES t_b(id) DEFERRABLE INITIALLY DEFERRED"),
            new FkConstraint(
                "t_b",
                "t_b_a_id_fkey",
                "FOREIGN KEY (a_id) REFERENCES t_a(id) DEFERRABLE INITIALLY DEFERRED"));
  }

  @Test
  void snapshot_cycleWithNonDeferrableFk_marksDropReAdd() throws SQLException {
    stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-snap-cyc-nd", "tenant_snap_cyc_nd", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_cyc_nd"))
        .thenReturn(List.of("t_a", "t_b"));
    when(jdbc.queryForList(FK_SQL, "tenant_snap_cyc_nd"))
        .thenReturn(
            List.of(
                Map.of(
                    "child_table", "t_a",
                    "parent_table", "t_b",
                    "constraint_name", "t_a_b_id_fkey",
                    "is_deferrable", Boolean.FALSE,
                    "constraint_def", "FOREIGN KEY (b_id) REFERENCES t_b(id)"),
                Map.of(
                    "child_table", "t_b",
                    "parent_table", "t_a",
                    "constraint_name", "t_b_a_id_fkey",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def",
                        "FOREIGN KEY (a_id) REFERENCES t_a(id) DEFERRABLE INITIALLY DEFERRED")));

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("pg-snap-");
    PgSnapshot snap = PgSnapshotCodec.decode(store.load(ref));
    assertThat(snap.insertOrder()).containsExactly("t_a", "t_b");
    assertThat(snap.cycleBatches()).hasSize(1);
    FkCycleBatch batch = snap.cycleBatches().get(0);

    assertThat(batch.constraintsDeferrable()).isFalse();
    assertThat(batch.constraints()).hasSize(2);
  }

  @Test
  void snapshot_sequenceDefaults_mapAndSkipsForeignAndSelfFk() throws SQLException, IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-snap-seq", "tenant_snap_seq", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_seq")).thenReturn(List.of("t_a"));
    when(jdbc.queryForList(FK_SQL, "tenant_snap_seq"))
        .thenReturn(
            List.of(
                Map.of(
                    "child_table", "t_a",
                    "parent_table", "outside_tbl",
                    "constraint_name", "t_a_out_fkey",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (out_id) REFERENCES outside_tbl(id)"),
                Map.of(
                    "child_table", "t_a",
                    "parent_table", "t_a",
                    "constraint_name", "t_a_self_fkey",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (self_id) REFERENCES t_a(id)")));
    when(jdbc.queryForList(SEQUENCES_SQL, String.class, "tenant_snap_seq"))
        .thenReturn(List.of("seq_a"));
    stubSequenceRow("SELECT last_value, is_called FROM tenant_snap_seq.seq_a", null, "true");

    String ref = driver.snapshot(shell(slot));

    PgSnapshot snapshot = PgSnapshotCodec.decode(store.load(ref));
    assertThat(snapshot.sequences().get("seq_a")).isEqualTo(new PgSequenceState(0L, true));
    assertThat(snapshot.cycleBatches()).isNull();
    InOrder order = inOrder(conn, snapshotStatement, copyManager);
    order.verify(conn).setAutoCommit(false);
    order.verify(snapshotStatement).execute("SET LOCAL ROLE \"u1\"");
    order.verify(copyManager).copyOut(anyString(), any(java.io.Writer.class));
    order
        .verify(snapshotStatement)
        .executeQuery("SELECT last_value, is_called FROM tenant_snap_seq.seq_a");
    order.verify(conn).rollback();
    order.verify(conn).setAutoCommit(true);
  }

  @Test
  void snapshot_storeSaveFails_throwsSnapshotFailed() throws SQLException {
    stubDataSourceChain();
    SnapshotStore failingStore = mock(SnapshotStore.class);
    doThrow(new SnapshotStoreException("disk full")).when(failingStore).save(anyString(), any());
    PostgresSlotDriver failingDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new PgPluginProperties(),
            failingStore,
            handle -> jdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected in this test");
            },
            (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
            meterRegistry);
    Slot slot =
        provisionedSlot(
            "s-snap-savefail", "tenant_snap_savefail", new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> failingDriver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SnapshotStoreException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void restore_corruptPayload_throwsRestoreFailed() {
    InMemorySnapshotStore corruptStore = new InMemorySnapshotStore();
    corruptStore.save("pg-snap-corrupt", new byte[] {1, 2, 3});
    Slot slot = newSlot("s-restore-corrupt", "tenant_restore_corrupt");

    assertThatThrownBy(
            () ->
                restoreDriverNoConnection(corruptStore)
                    .restoreSameNamespace(seedReq(slot), "pg-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_storeLoadFails_throwsRestoreFailed() {
    SnapshotStore failingStore = mock(SnapshotStore.class);
    doThrow(new SnapshotStoreException("disk read error"))
        .when(failingStore)
        .load("pg-snap-iofail");
    Slot slot = newSlot("s-restore-iofail", "tenant_restore_iofail");

    assertThatThrownBy(
            () ->
                restoreDriverNoConnection(failingStore)
                    .restoreSameNamespace(seedReq(slot), "pg-snap-iofail"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot payload corrupt or unreadable")
        .hasCauseInstanceOf(SnapshotStoreException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_cycleBatchDeferrable_setConstraintsAroundCopyIn()
      throws SQLException, java.io.IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-restore-cyc", "tenant_restore_cyc", new SlotCredentials("u1", "p1", null));
    FkCycleBatch deferrableBatch =
        new FkCycleBatch(
            List.of("t_a", "t_b"),
            true,
            List.of(
                new FkConstraint(
                    "t_a",
                    "t_a_b_id_fkey",
                    "FOREIGN KEY (b_id) REFERENCES t_b(id) DEFERRABLE INITIALLY DEFERRED"),
                new FkConstraint(
                    "t_b",
                    "t_b_a_id_fkey",
                    "FOREIGN KEY (a_id) REFERENCES t_a(id) DEFERRABLE INITIALLY DEFERRED")));
    store.save(
        "pg-snap-cyc-ut",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-cyc",
                "tenant_snap_cyc",
                Map.of("t_a", "a,b\n", "t_b", "a,b\n"),
                Map.of(),
                List.of("t_a", "t_b"),
                null,
                List.of(deferrableBatch))));

    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);

    assertThatCode(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-cyc-ut"))
        .doesNotThrowAnyException();
    org.mockito.InOrder order = org.mockito.Mockito.inOrder(stmt, copyManager);
    order.verify(stmt).execute("TRUNCATE TABLE tenant_restore_cyc.t_b CASCADE");
    order.verify(stmt).execute("TRUNCATE TABLE tenant_restore_cyc.t_a CASCADE");
    order.verify(stmt).execute("SET CONSTRAINTS ALL DEFERRED");
    order
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_cyc.t_a FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    order
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_cyc.t_b FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    order.verify(stmt).execute("SET CONSTRAINTS ALL IMMEDIATE");
    verify(conn).commit();
  }

  @Test
  void restore_cycleBatchNonDeferrable_dropsThenReadds() throws SQLException, java.io.IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-restore-nd", "tenant_restore_nd", new SlotCredentials("u1", "p1", null));
    FkCycleBatch nonDeferrableBatch =
        new FkCycleBatch(
            List.of("t_a", "t_b"),
            false,
            List.of(
                new FkConstraint("t_a", "t_a_b_id_fkey", "FOREIGN KEY (b_id) REFERENCES t_b(id)"),
                new FkConstraint("t_b", "t_b_a_id_fkey", "FOREIGN KEY (a_id) REFERENCES t_a(id)")));
    store.save(
        "pg-snap-cyc-nd",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-nd",
                "tenant_snap_cyc",
                Map.of("t_a", "a,b\n", "t_b", "a,b\n"),
                Map.of(),
                List.of("t_a", "t_b"),
                null,
                List.of(nonDeferrableBatch))));

    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    PreparedStatement existsPs = mock(PreparedStatement.class);
    java.sql.ResultSet existsRs = mock(java.sql.ResultSet.class);
    when(conn.prepareStatement(
            "SELECT EXISTS (SELECT 1 FROM pg_constraint"
                + " WHERE conrelid = to_regclass(?) AND conname = ?)"))
        .thenReturn(existsPs);
    when(existsPs.executeQuery()).thenReturn(existsRs);
    when(existsRs.next()).thenReturn(true);
    when(existsRs.getBoolean(1)).thenReturn(true);

    assertThatCode(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-cyc-nd"))
        .doesNotThrowAnyException();
    org.mockito.InOrder order = org.mockito.Mockito.inOrder(stmt, copyManager);
    order.verify(stmt).execute("TRUNCATE TABLE tenant_restore_nd.t_b CASCADE");
    order.verify(stmt).execute("TRUNCATE TABLE tenant_restore_nd.t_a CASCADE");
    order.verify(stmt).execute("ALTER TABLE \"t_a\" DROP CONSTRAINT \"t_a_b_id_fkey\"");
    order.verify(stmt).execute("ALTER TABLE \"t_b\" DROP CONSTRAINT \"t_b_a_id_fkey\"");
    order
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_nd.t_a FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    order
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_nd.t_b FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    order
        .verify(stmt)
        .execute(
            "ALTER TABLE \"t_a\" ADD CONSTRAINT \"t_a_b_id_fkey\""
                + " FOREIGN KEY (b_id) REFERENCES t_b(id)");
    order
        .verify(stmt)
        .execute(
            "ALTER TABLE \"t_b\" ADD CONSTRAINT \"t_b_a_id_fkey\""
                + " FOREIGN KEY (a_id) REFERENCES t_a(id)");

    verify(existsPs).setString(1, "t_a");
    verify(existsPs).setString(2, "t_a_b_id_fkey");
    verify(conn).commit();
  }

  @Test
  void restore_cycleBatchConstraintsAbsent_skipsDropAndAdd()
      throws SQLException, java.io.IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-restore-abs", "tenant_restore_abs", new SlotCredentials("u1", "p1", null));
    FkCycleBatch nonDeferrableBatch =
        new FkCycleBatch(
            List.of("t_a", "t_b"),
            false,
            List.of(
                new FkConstraint("t_a", "t_a_b_id_fkey", "FOREIGN KEY (b_id) REFERENCES t_b(id)"),
                new FkConstraint("t_b", "t_b_a_id_fkey", "FOREIGN KEY (a_id) REFERENCES t_a(id)")));
    store.save(
        "pg-snap-cyc-abs",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-abs",
                "tenant_snap_cyc",
                Map.of("t_a", "a,b\n", "t_b", "a,b\n"),
                Map.of(),
                List.of("t_a", "t_b"),
                null,
                List.of(nonDeferrableBatch))));

    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    PreparedStatement existsPs = mock(PreparedStatement.class);
    java.sql.ResultSet existsRs = mock(java.sql.ResultSet.class);
    when(conn.prepareStatement(
            "SELECT EXISTS (SELECT 1 FROM pg_constraint"
                + " WHERE conrelid = to_regclass(?) AND conname = ?)"))
        .thenReturn(existsPs);
    when(existsPs.executeQuery()).thenReturn(existsRs);
    when(existsRs.next()).thenReturn(true);
    when(existsRs.getBoolean(1)).thenReturn(false);

    assertThatCode(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-cyc-abs"))
        .doesNotThrowAnyException();
    verify(stmt, never()).execute(contains("DROP CONSTRAINT"));
    verify(stmt, never()).execute(contains("ADD CONSTRAINT"));
    org.mockito.InOrder copyOrder = org.mockito.Mockito.inOrder(copyManager);
    copyOrder
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_abs.t_a FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    copyOrder
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_abs.t_b FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    verify(conn).commit();
  }

  @Test
  void restore_cycleBatchMismatchInsertOrder_throwsRestoreFailed() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-restore-mism", "tenant_restore_mism", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-cyc-mism",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-mism",
                "tenant_snap_cyc",
                Map.of("t_b", "a,b\n", "t_c", "a,b\n"),
                Map.of(),
                List.of("t_b", "t_c"),
                null,
                List.of(
                    new FkCycleBatch(
                        List.of("t_a", "t_b"),
                        true,
                        List.of(
                            new FkConstraint(
                                "t_a",
                                "t_a_b_id_fkey",
                                "FOREIGN KEY (b_id) REFERENCES t_b(id)")))))));
    when(conn.createStatement()).thenReturn(mock(Statement.class));

    assertThatThrownBy(
            () -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-cyc-mism"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("cycle batch")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restoreCrossNamespace_legacyPayloadWithoutSchemaDdl_throwsBadRequest() {
    Slot slot =
        provisionedSlot(
            "s-cross-legacy", "tenant_cross_legacy", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-legacy",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-cross-legacy",
                "kg_source01",
                Map.of("t", "id\n1\n"),
                Map.of(),
                List.of("t"))));

    assertThatThrownBy(
            () ->
                restoreDriverNoConnection(store)
                    .restoreCrossNamespace(seedReq(slot), "pg-snap-legacy"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pre-pg_dump format")
        .hasMessageContaining("requires re-snapshot");

    verify(jdbc, never()).getDataSource();
  }

  @Test
  void restoreCrossNamespace_executesSearchPathThenRewrittenDdlThenDataInOrder()
      throws SQLException, java.io.IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-cross-order", "tenant_cross_target", new SlotCredentials("u1", "p1", null));
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    String ddl =
        "CREATE SCHEMA kg_source01;\n"
            + "\\restrict tok\n"
            + "SELECT pg_catalog.set_config('search_path', '', false);\n"
            + "CREATE TABLE kg_source01.t (id int);\n"
            + "ALTER TABLE ONLY kg_source01.t ADD CONSTRAINT t_pkey PRIMARY KEY (id);\n"
            + "\\unrestrict tok\n";
    store.save(
        "pg-snap-cross",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-cross-order",
                "kg_source01",
                Map.of("t", "id\n1\n"),
                Map.of("t_id_seq", new PgSequenceState(7L, true)),
                List.of("t"),
                ddl)));

    assertThatCode(() -> restoreDriver(conn).restoreCrossNamespace(seedReq(slot), "pg-snap-cross"))
        .doesNotThrowAnyException();

    org.mockito.InOrder order = org.mockito.Mockito.inOrder(stmt, copyManager, conn);
    order.verify(conn).setAutoCommit(false);
    order.verify(stmt).execute("SET search_path TO \"tenant_cross_target\", public");

    org.mockito.ArgumentCaptor<String> ddlCaptor =
        org.mockito.ArgumentCaptor.forClass(String.class);
    order.verify(stmt).execute(ddlCaptor.capture());
    String executedDdl = ddlCaptor.getValue();
    org.assertj.core.api.Assertions.assertThat(executedDdl)
        .doesNotContain("CREATE SCHEMA ")
        .doesNotContain("restrict")
        .doesNotContain("set_config")
        .doesNotContain("kg_source01")
        .contains("CREATE TABLE tenant_cross_target.t (id int);")
        .contains("ADD CONSTRAINT t_pkey PRIMARY KEY (id)");

    order
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_cross_target.t FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    order.verify(stmt).execute("SELECT setval('tenant_cross_target.t_id_seq', 7, true)");
    order.verify(conn).commit();
  }

  @Test
  void restoreCrossNamespace_ddlFails_rollsBackAndThrowsRestoreFailed()
      throws SQLException, java.io.IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-cross-fail", "tenant_cross_fail", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-cross-fail",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-cross-fail",
                "kg_source02",
                Map.of(),
                Map.of(),
                List.of(),
                "CREATE TABLE kg_source02.t (id int);\n")));
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);

    doReturn(true)
        .doThrow(new SQLException("syntax error in dump"))
        .when(stmt)
        .execute(anyString());

    assertThatThrownBy(
            () -> restoreDriver(conn).restoreCrossNamespace(seedReq(slot), "pg-snap-cross-fail"))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SQLException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
    verify(conn).rollback();
    verify(conn, never()).commit();
  }

  @Test
  void restore_setAutoCommitFails_rollsBackAndThrows() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-restore-ac", "tenant_restore_ac", new SlotCredentials("u1", "p1", null));
    String ref = driver.snapshot(shell(slot));
    org.mockito.Mockito.clearInvocations(conn);
    doThrow(new SQLException("autocommit boom")).when(conn).setAutoCommit(false);

    assertThatThrownBy(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SQLException.class);
    verify(conn).rollback();
  }

  @Test
  void restore_rollbackAlsoFails_warnsAndThrows() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-restore-rb", "tenant_restore_rb", new SlotCredentials("u1", "p1", null));
    String ref = driver.snapshot(shell(slot));
    org.mockito.Mockito.clearInvocations(conn);
    doThrow(new SQLException("autocommit boom")).when(conn).setAutoCommit(false);
    doThrow(new SQLException("rollback boom")).when(conn).rollback();

    assertThatThrownBy(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SQLException.class);
    verify(conn).rollback();
  }

  @Test
  void restore_closeFails_warnsOnlyAndCompletes() throws SQLException {
    Connection conn = stubDataSourceChain();
    when(conn.createStatement()).thenReturn(mock(Statement.class));
    Slot slot =
        provisionedSlot("s-restore-cl", "tenant_restore_cl", new SlotCredentials("u1", "p1", null));
    String ref = driver.snapshot(shell(slot));
    doThrow(new SQLException("close boom")).when(conn).close();

    assertThatCode(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), ref))
        .doesNotThrowAnyException();
    verify(conn).commit();
  }

  private CopyManager copyManager;

  private Statement snapshotStatement;

  private Connection stubDataSourceChain() throws SQLException {
    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    PGConnection pgConnection = mock(PGConnection.class);
    snapshotStatement = mock(Statement.class);
    copyManager = mock(CopyManager.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    lenient().when(conn.getAutoCommit()).thenReturn(true);
    lenient().when(conn.createStatement()).thenReturn(snapshotStatement);
    when(conn.unwrap(PGConnection.class)).thenReturn(pgConnection);
    when(pgConnection.getCopyAPI()).thenReturn(copyManager);

    try {
      lenient().doReturn(0L).when(copyManager).copyOut(anyString(), any(java.io.Writer.class));
    } catch (java.io.IOException neverThrownByMock) {
      throw new IllegalStateException(neverThrownByMock);
    }

    PreparedStatement matviewPs = mock(PreparedStatement.class);
    java.sql.ResultSet matviewRs = mock(java.sql.ResultSet.class);
    lenient().when(conn.prepareStatement(anyString())).thenReturn(matviewPs);
    lenient().when(matviewPs.executeQuery()).thenReturn(matviewRs);
    lenient().when(matviewRs.next()).thenReturn(false);
    return conn;
  }

  private void stubSequenceRow(String sql, Object lastValue, Object isCalled) throws SQLException {
    ResultSet rows = mock(ResultSet.class);
    when(snapshotStatement.executeQuery(sql)).thenReturn(rows);
    when(rows.next()).thenReturn(true);
    when(rows.getObject("last_value")).thenReturn(lastValue);
    when(rows.getObject("is_called")).thenReturn(isCalled);
  }

  private PostgresSlotDriver restoreDriver(Connection conn) {
    return new PostgresSlotDriver(
        catalog,
        new InMemoryCredentialGroupMembership(),
        new PgPluginProperties(),
        store,
        handle -> jdbc,
        req -> conn,
        (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
        meterRegistry);
  }

  private PostgresSlotDriver restoreDriverNoConnection(SnapshotStore snapshotStore) {
    return new PostgresSlotDriver(
        catalog,
        new InMemoryCredentialGroupMembership(),
        new PgPluginProperties(),
        snapshotStore,
        handle -> jdbc,
        req -> {
          throw new IllegalStateException("seed connection not expected in this test");
        },
        (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
        meterRegistry);
  }

  private PostgresSlotDriver restoreDriverConnectFails() {
    return new PostgresSlotDriver(
        catalog,
        new InMemoryCredentialGroupMembership(),
        new PgPluginProperties(),
        store,
        handle -> jdbc,
        req -> {
          throw new SQLException("pool exhausted");
        },
        (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
        meterRegistry);
  }

  private Slot provisionedSlot(AcquireResult out) {
    return provisionedSlot(SLOT_ID, out.resourceName(), out.credentials());
  }

  private Slot provisionedSlot(String slotId, String resourceName, SlotCredentials credentials) {
    return new Slot(
        slotId,
        "postgresql",
        resourceName,
        null,
        null,
        credentials,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        INSTANCE);
  }

  private Slot newSlot(String id, String resourceName) {
    return new Slot(
        id,
        "postgresql",
        resourceName,
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        INSTANCE);
  }

  @Test
  void provision_privilegeDenied42501_wrappedWithExtensionsHint() throws SQLException {
    Slot slot =
        provisionedSlot(
            SLOT_ID, "kg_" + DERIVED_HEX + "_it_x", new SlotCredentials("u1", "p1", null));
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.execute(anyString()))
        .thenThrow(new SQLException("ERROR: permission denied for schema public", "42501"));
    PostgresSlotDriver slotCredDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new com.wxcount.kailash.plugin.pg.driver.PgPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn,
            meterRegistry);

    assertThatThrownBy(
            () ->
                slotCredDriver.provision(
                    seedReq(slot),
                    PgSpecTranslator.toSeedPayload(
                        new PgSeedSpec(List.of("CREATE EXTENSION pg_trgm")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("KAILASH_PLUGIN_PG_EXTENSIONS");
  }

  @Test
  void acquire_nullSuffix_skipsSuffixValidation_noTrailingSegment() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec(null, new PgSeedSpec(List.of()), null);

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).isEqualTo("kg_" + DERIVED_HEX);
    assertThat(runAcquireCallback()).contains("CREATE SCHEMA \"kg_" + DERIVED_HEX + "\"");
  }

  @Test
  void acquire_nullExtensionInConfiguredList_throwsBadRequest() {
    PgPluginProperties props = new PgPluginProperties();
    props.setExtensions(Arrays.asList("ltree", null));
    PostgresSlotDriver nullExtDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            props,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);

    assertThatThrownBy(() -> nullExtDriver.prepareInstance(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid extension name");

    verify(jdbc, never()).execute(anyString());
  }

  @Test
  void provision_emptySeedSqlPayload_isNoOp() {
    Slot slot =
        provisionedSlot(
            SLOT_ID, "kg_" + DERIVED_HEX + "_it_x", new SlotCredentials("u1", "p1", null));

    driver.provision(seedReq(slot), new PgSeedPayload(List.of()));

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void snapshot_serverVersionNumNull_throwsSnapshotFailed() {
    when(jdbc.queryForObject("SELECT current_setting('server_version_num')::int", Integer.class))
        .thenReturn(null);
    Slot slot =
        provisionedSlot(
            "s-snap-vernull", "tenant_snap_vernull", new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("server_version_num query returned null")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void snapshot_dumpReturnsNull_payloadCarriesNullSchemaDdl() throws SQLException {
    stubDataSourceChain();
    PostgresSlotDriver nullDumpDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new PgPluginProperties(),
            store,
            handle -> jdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected in this test");
            },
            (instance, schema, serverMajor, slotRole) -> null,
            meterRegistry);
    Slot slot =
        provisionedSlot(
            "s-snap-nulldump", "tenant_snap_nulldump", new SlotCredentials("u1", "p1", null));

    String ref = nullDumpDriver.snapshot(shell(slot));

    assertThat(ref).startsWith("pg-snap-");
    assertThat(PgSnapshotCodec.decode(store.load(ref)).schemaDdl()).isNull();
  }

  @Test
  void snapshot_cycleMemberReferencesOutsideParent_edgeExcludedFromBatch() throws SQLException {
    stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-snap-cyc-out", "tenant_snap_cyc_out", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_cyc_out"))
        .thenReturn(List.of("t_a", "t_b", "t_c"));
    when(jdbc.queryForList(FK_SQL, "tenant_snap_cyc_out"))
        .thenReturn(
            List.of(
                Map.of(
                    "child_table", "t_a",
                    "parent_table", "t_b",
                    "constraint_name", "c_ab",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (b_id) REFERENCES t_b(id)"),
                Map.of(
                    "child_table", "t_b",
                    "parent_table", "t_a",
                    "constraint_name", "c_ba",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (a_id) REFERENCES t_a(id)"),

                Map.of(
                    "child_table", "t_a",
                    "parent_table", "t_c",
                    "constraint_name", "c_ac",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (c_id) REFERENCES t_c(id)")));

    String ref = driver.snapshot(shell(slot));

    PgSnapshot snap = PgSnapshotCodec.decode(store.load(ref));
    assertThat(snap.cycleBatches()).hasSize(1);
    FkCycleBatch batch = snap.cycleBatches().get(0);
    assertThat(batch.tables()).containsExactly("t_a", "t_b");
    assertThat(batch.constraints())
        .extracting(FkConstraint::constraintName)
        .containsExactlyInAnyOrder("c_ab", "c_ba");
    assertThat(snap.insertOrder()).containsExactly("t_c", "t_a", "t_b");
  }

  @Test
  void snapshot_fkRowChildOutsideTableList_rowSkipped() throws SQLException {
    stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-snap-ghost", "tenant_snap_ghost", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_ghost"))
        .thenReturn(List.of("t_a", "t_b"));
    when(jdbc.queryForList(FK_SQL, "tenant_snap_ghost"))
        .thenReturn(
            List.of(
                Map.of(
                    "child_table", "t_ghost",
                    "parent_table", "t_a",
                    "constraint_name", "c_ghost",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (a_id) REFERENCES t_a(id)"),
                Map.of(
                    "child_table", "t_b",
                    "parent_table", "t_a",
                    "constraint_name", "c_ba",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (a_id) REFERENCES t_a(id)")));

    String ref = driver.snapshot(shell(slot));

    PgSnapshot snap = PgSnapshotCodec.decode(store.load(ref));
    assertThat(snap.cycleBatches()).isNull();
    assertThat(snap.insertOrder()).containsExactly("t_a", "t_b");
  }

  @Test
  void snapshot_diamondFk_batchWithTwoParents_topologicallyOrdered() throws SQLException {
    stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-snap-diamond", "tenant_snap_diamond", new SlotCredentials("u1", "p1", null));
    when(jdbc.queryForList(TABLES_SQL, String.class, "tenant_snap_diamond"))
        .thenReturn(List.of("t_p", "t_q", "t_r"));
    when(jdbc.queryForList(FK_SQL, "tenant_snap_diamond"))
        .thenReturn(
            List.of(
                Map.of(
                    "child_table", "t_q",
                    "parent_table", "t_p",
                    "constraint_name", "c_qp",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (p_id) REFERENCES t_p(id)"),
                Map.of(
                    "child_table", "t_r",
                    "parent_table", "t_q",
                    "constraint_name", "c_rq",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (q_id) REFERENCES t_q(id)"),
                Map.of(
                    "child_table", "t_r",
                    "parent_table", "t_p",
                    "constraint_name", "c_rp",
                    "is_deferrable", Boolean.TRUE,
                    "constraint_def", "FOREIGN KEY (p_id) REFERENCES t_p(id)")));

    String ref = driver.snapshot(shell(slot));

    PgSnapshot snap = PgSnapshotCodec.decode(store.load(ref));
    assertThat(snap.cycleBatches()).isNull();
    assertThat(snap.insertOrder()).containsExactly("t_p", "t_q", "t_r");
  }

  @Test
  void restore_getConnectionFails_skipsRollbackAndClose_throwsRestoreFailed() {
    Slot slot =
        provisionedSlot(
            "s-restore-connfail", "tenant_restore_cf", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-cf",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-connfail", "tenant_restore_cf", Map.of(), Map.of(), List.of())));

    assertThatThrownBy(
            () -> restoreDriverConnectFails().restoreSameNamespace(seedReq(slot), "pg-snap-cf"))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SQLException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_emptyCycleBatchesList_copiesPerTableWithoutConstraintHandling()
      throws SQLException, java.io.IOException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-restore-ec", "tenant_restore_ec", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-ec",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-ec",
                "tenant_snap_ec",
                Map.of("t_a", "a,b\n", "t_b", "a,b\n"),
                Map.of(),
                List.of("t_a", "t_b"),
                null,
                List.of())));
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);

    assertThatCode(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-ec"))
        .doesNotThrowAnyException();

    org.mockito.InOrder order = org.mockito.Mockito.inOrder(copyManager);
    order
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_ec.t_a FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    order
        .verify(copyManager)
        .copyIn(
            eq("COPY tenant_restore_ec.t_b FROM STDIN WITH (FORMAT csv, HEADER)"),
            any(java.io.Reader.class));
    verify(stmt, never()).execute(contains("SET CONSTRAINTS"));
    verify(stmt, never()).execute(contains("CONSTRAINT"));
  }

  @Test
  void restore_cycleBatchExtendsPastInsertOrderEnd_throwsRestoreFailed() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-restore-ext", "tenant_restore_ext", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-ext",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-ext",
                "tenant_snap_ext",
                Map.of("t_b", "a,b\n"),
                Map.of(),
                List.of("t_b"),
                null,
                List.of(
                    new FkCycleBatch(
                        List.of("t_a", "t_b"),
                        true,
                        List.of(
                            new FkConstraint(
                                "t_a", "c_ab", "FOREIGN KEY (b_id) REFERENCES t_b(id)")))))));
    when(conn.createStatement()).thenReturn(mock(Statement.class));

    assertThatThrownBy(() -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-ext"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("cycle batch tables do not match insertOrder")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_insertOrderReferencesMissingDump_throwsRestoreFailed() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-restore-miss", "tenant_restore_miss", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-miss",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-miss",
                "tenant_snap_miss",
                Map.of("t_a", "a,b\n"),
                Map.of(),
                List.of("t_a", "t_ghost"))));
    when(conn.createStatement()).thenReturn(mock(Statement.class));

    assertThatThrownBy(
            () -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-miss"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("insertOrder references missing dump")
        .hasMessageContaining("t_ghost")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_constraintProbeReturnsNoRow_throwsIllegalState() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot(
            "s-restore-norow", "tenant_restore_norow", new SlotCredentials("u1", "p1", null));
    FkCycleBatch nonDeferrableBatch =
        new FkCycleBatch(
            List.of("t_a", "t_b"),
            false,
            List.of(
                new FkConstraint("t_a", "t_a_b_id_fkey", "FOREIGN KEY (b_id) REFERENCES t_b(id)"),
                new FkConstraint("t_b", "t_b_a_id_fkey", "FOREIGN KEY (a_id) REFERENCES t_a(id)")));
    store.save(
        "pg-snap-norow",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-restore-norow",
                "tenant_snap_norow",
                Map.of("t_a", "a,b\n", "t_b", "a,b\n"),
                Map.of(),
                List.of("t_a", "t_b"),
                null,
                List.of(nonDeferrableBatch))));
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    PreparedStatement existsPs = mock(PreparedStatement.class);
    java.sql.ResultSet existsRs = mock(java.sql.ResultSet.class);
    when(conn.prepareStatement(anyString())).thenReturn(existsPs);
    when(existsPs.executeQuery()).thenReturn(existsRs);
    when(existsRs.next()).thenReturn(false);

    assertThatThrownBy(
            () -> restoreDriver(conn).restoreSameNamespace(seedReq(slot), "pg-snap-norow"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("constraint exists probe returned no row");
  }

  @Test
  void restoreCrossNamespace_blankSchemaDdl_throwsBadRequest() {
    Slot slot =
        provisionedSlot(
            "s-cross-blank", "tenant_cross_blank", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-blank",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-cross-blank",
                "kg_source03",
                Map.of("t", "id\n1\n"),
                Map.of(),
                List.of("t"),
                "   \n")));

    assertThatThrownBy(
            () ->
                restoreDriverNoConnection(store)
                    .restoreCrossNamespace(seedReq(slot), "pg-snap-blank"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pre-pg_dump format")
        .hasMessageContaining("requires re-snapshot");
    verify(jdbc, never()).getDataSource();
  }

  @Test
  void restoreCrossNamespace_getConnectionFails_skipsRollbackAndClose() {
    Slot slot =
        provisionedSlot(
            "s-cross-connfail", "tenant_cross_cf", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-cross-cf",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-cross-connfail",
                "kg_source04",
                Map.of(),
                Map.of(),
                List.of(),
                "CREATE TABLE kg_source04.t (id int);\n")));

    assertThatThrownBy(
            () ->
                restoreDriverConnectFails()
                    .restoreCrossNamespace(seedReq(slot), "pg-snap-cross-cf"))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SQLException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restoreCrossNamespace_rollbackAlsoFails_warnsAndThrowsOriginal() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-cross-rb", "tenant_cross_rb", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-cross-rb",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-cross-rb",
                "kg_source05",
                Map.of(),
                Map.of(),
                List.of(),
                "CREATE TABLE kg_source05.t (id int);\n")));
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);

    doReturn(true)
        .doThrow(new SQLException("syntax error in dump"))
        .when(stmt)
        .execute(anyString());
    doThrow(new SQLException("rollback boom")).when(conn).rollback();

    assertThatThrownBy(
            () -> restoreDriver(conn).restoreCrossNamespace(seedReq(slot), "pg-snap-cross-rb"))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(SQLException.class);
    verify(conn).rollback();
    verify(conn, never()).commit();
  }

  @Test
  void restoreCrossNamespace_closeFails_warnsOnlyAndCompletes() throws SQLException {
    Connection conn = stubDataSourceChain();
    Slot slot =
        provisionedSlot("s-cross-cl", "tenant_cross_cl", new SlotCredentials("u1", "p1", null));
    store.save(
        "pg-snap-cross-cl",
        PgSnapshotCodec.encode(
            new PgSnapshot(
                "s-cross-cl",
                "kg_source06",
                Map.of("t", "id\n1\n"),
                Map.of(),
                List.of("t"),
                "CREATE TABLE kg_source06.t (id int);\n")));
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    doThrow(new SQLException("close boom")).when(conn).close();

    assertThatCode(
            () -> restoreDriver(conn).restoreCrossNamespace(seedReq(slot), "pg-snap-cross-cl"))
        .doesNotThrowAnyException();
    verify(conn).commit();
  }

  @Test
  @SuppressWarnings("PMD.AvoidAccessibilityChange")
  void kahnTopSortBatches_overlappingBatchMembers_invariantAndDuplicatePollDefensesHit()
      throws Exception {
    Method kahn = declaredKahnMethod();
    Object edge = newFkEdge("t_a", "t_b", "c_ab", "FOREIGN KEY (b_id) REFERENCES t_b(id)");

    List<String> tables = List.of("t_a", "t_b", "t_c");
    Map<String, Integer> tableIndex = new HashMap<>();
    for (int i = 0; i < tables.size(); i++) {
      tableIndex.put(tables.get(i), i);
    }

    List<List<Integer>> sccMembers = List.of(List.of(1), List.of(1, 2));

    Throwable thrown =
        catchThrowable(
            () -> kahn.invoke(null, "tenant_inv", tables, tableIndex, List.of(edge), sccMembers));

    assertThat(thrown).isInstanceOf(InvocationTargetException.class);
    assertThat(thrown.getCause())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("topological order invariant violated")
        .hasMessageContaining("sorted 1 of 2");
    assertThat(((InternalErrorException) thrown.getCause()).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  @SuppressWarnings("PMD.AvoidAccessibilityChange")
  void kahnTopSortBatches_duplicateTableNames_alreadyProcessedChildSkipBranchHit()
      throws Exception {
    Method kahn = declaredKahnMethod();
    Object edge = newFkEdge("t_b", "t_d", "c_bd", "FOREIGN KEY (b_id) REFERENCES t_d(id)");

    List<String> tables = List.of("t_d", "t_b", "t_b", "t_c");
    Map<String, Integer> tableIndex = new HashMap<>();
    for (int i = 0; i < tables.size(); i++) {
      tableIndex.put(tables.get(i), i);
    }
    List<List<Integer>> sccMembers = List.of(List.of(0), List.of(1), List.of(2));

    Throwable thrown =
        catchThrowable(
            () -> kahn.invoke(null, "tenant_inv", tables, tableIndex, List.of(edge), sccMembers));

    assertThat(thrown).isInstanceOf(InvocationTargetException.class);
    assertThat(thrown.getCause())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("topological order invariant violated")
        .hasMessageContaining("sorted 2 of 3");
    assertThat(((InternalErrorException) thrown.getCause()).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  private Method declaredKahnMethod() throws ReflectiveOperationException {
    Method kahn =
        Class.forName("com.wxcount.kailash.plugin.pg.driver.PgFkTopoPlanner")
            .getDeclaredMethod(
                "kahnTopSortBatches", String.class, List.class, Map.class, List.class, List.class);
    kahn.setAccessible(true);
    return kahn;
  }

  private Object newFkEdge(String child, String parent, String constraintName, String definition)
      throws Exception {
    Class<?> fkEdgeClass =
        Class.forName("com.wxcount.kailash.plugin.pg.driver.PgFkTopoPlanner$FkEdge");
    Constructor<?> edgeCtor =
        fkEdgeClass.getDeclaredConstructor(
            String.class, String.class, String.class, boolean.class, String.class);
    edgeCtor.setAccessible(true);
    return edgeCtor.newInstance(child, parent, constraintName, Boolean.TRUE, definition);
  }

  @Test
  void safeFailureReason_classifiesUnsupportedOperation() {
    Object reason =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            PostgresSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(reason).isEqualTo("unsupported_operation");
  }

  @Test
  void prepareInstance_poolEnabled_validatesPgbouncerVersionBeforeEmptyExtensionReturn()
      throws SQLException {
    PgPluginProperties properties = new PgPluginProperties();
    properties.setExtensions(List.of());
    PostgresSlotDriver poolDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            properties,
            store,
            handle -> jdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected in this test");
            },
            (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
            meterRegistry);
    InstanceHandle poolInstance =
        new InstanceHandle(
            INSTANCE_NAME,
            "postgresql",
            "18",
            "jdbc:postgresql://ut:5432/kailash",
            null,
            new SlotCredentials("kailash", "kailash", null),
            Map.of(
                InstanceHandle.POOL_ENABLED_ATTRIBUTE, "true",
                InstanceHandle.POOL_ENDPOINT_ATTRIBUTE, "jdbc:postgresql://pooler:6432/kailash"));
    Connection connection = mock(Connection.class);
    PGConnection pgConnection = mock(PGConnection.class);
    when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
    when(pgConnection.getParameterStatus("pgbouncer.version")).thenReturn("1.26.2", "1.26.1");
    SQLException poolEndpointFailure = new SQLException("pool endpoint unavailable");

    try (MockedStatic<java.sql.DriverManager> driverManager =
        mockStatic(java.sql.DriverManager.class)) {
      driverManager
          .when(
              () ->
                  java.sql.DriverManager.getConnection(
                      "jdbc:postgresql://pooler:6432/kailash", "kailash", "kailash"))
          .thenReturn(connection);

      poolDriver.prepareInstance(poolInstance);
      assertThatThrownBy(() -> poolDriver.prepareInstance(poolInstance))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("PgBouncer >= 1.26.2");

      driverManager
          .when(
              () ->
                  java.sql.DriverManager.getConnection(
                      "jdbc:postgresql://pooler:6432/kailash", "kailash", "kailash"))
          .thenThrow(poolEndpointFailure);
      assertThatThrownBy(() -> poolDriver.prepareInstance(poolInstance))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("failed to read pgbouncer.version");
    }
  }

  @Test
  void pgbouncerVersionGuard_rejectsMissingMalformedAndOldVersions() {
    Object missing =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            PostgresSlotDriver.class, "supportsPoolIdleTimeout", (Object) null);
    Object malformed =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            PostgresSlotDriver.class, "supportsPoolIdleTimeout", "1.26");
    Object nonNumeric =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            PostgresSlotDriver.class, "supportsPoolIdleTimeout", "1.x.2");
    Object old =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            PostgresSlotDriver.class, "supportsPoolIdleTimeout", "1.26.1");
    Object supported =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            PostgresSlotDriver.class, "supportsPoolIdleTimeout", "1.26.2");
    assertThat(missing).isEqualTo(false);
    assertThat(malformed).isEqualTo(false);
    assertThat(nonNumeric).isEqualTo(false);
    assertThat(old).isEqualTo(false);
    assertThat(supported).isEqualTo(true);
  }

  @Test
  void probeLogs_slotIdFailure_isRethrown() {
    ShellRequest request = mock(ShellRequest.class);
    when(request.slotId())
        .thenReturn("slot-logs")
        .thenThrow(new IllegalStateException("slot id failed"))
        .thenReturn("slot-logs");

    assertThatThrownBy(() -> driver.probeLogs(request, 0, 50, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("slot id failed");
  }

  @Test
  void dropSchemaWithLockTimeout_nullSchema_isNoOp() {
    Object result =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            PostgresSlotDriver.class, "dropSchemaWithLockTimeout", jdbc, (Object) null);
    assertThat(result).isNull();
    verify(jdbc, never()).execute(any(ConnectionCallback.class));
  }

  @Test
  void dropRoleAfterBackendsGone_rejectsRoleWithRemainingBackends() {
    stubRoleExists();
    when(jdbc.queryForObject(
            "SELECT count(*) FROM pg_stat_activity WHERE usename = ?", Long.class, "ku_role"))
        .thenReturn(1L);

    assertThatThrownBy(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    PostgresSlotDriver.class,
                    "dropRoleAfterBackendsGone",
                    jdbc,
                    "ku_role",
                    INSTANCE_HANDLE))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("cannot drop role while backends remain");
  }

  @Test
  void revokeAndTerminateBackends_missingTerminateRowFailsFast() throws SQLException {
    stubRoleExists();
    when(jdbc.queryForList(
            "SELECT pid FROM pg_stat_activity WHERE usename = ?", Long.class, "ku_role"))
        .thenReturn(List.of(7L));
    Connection connection = mock(Connection.class);
    Statement statement = mock(Statement.class);
    PreparedStatement terminate = mock(PreparedStatement.class);
    ResultSet resultSet = mock(ResultSet.class);
    when(connection.createStatement()).thenReturn(statement);
    when(connection.prepareStatement(anyString())).thenReturn(terminate);
    when(terminate.executeQuery()).thenReturn(resultSet);
    when(resultSet.next()).thenReturn(false);
    doAnswer(
            invocation -> {
              ConnectionCallback<Void> callback = invocation.getArgument(0);
              return callback.doInConnection(connection);
            })
        .when(jdbc)
        .execute(any(ConnectionCallback.class));

    assertThatThrownBy(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    PostgresSlotDriver.class,
                    "revokeAndTerminateBackends",
                    jdbc,
                    "ku_role",
                    "kg_schema"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("pg_terminate_backend returned no row");
  }

  @Test
  void revokeAndTerminateBackends_interruptedWaitFailsFastAndRestoresInterrupt()
      throws SQLException {
    stubRoleExists();
    when(jdbc.queryForObject(
            "SELECT count(*) FROM pg_stat_activity WHERE usename = ?", Long.class, "ku_role"))
        .thenReturn(1L);
    Connection connection = mock(Connection.class);
    when(connection.createStatement()).thenReturn(mock(Statement.class));
    doAnswer(
            invocation -> {
              ConnectionCallback<Void> callback = invocation.getArgument(0);
              return callback.doInConnection(connection);
            })
        .when(jdbc)
        .execute(any(ConnectionCallback.class));

    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(
              () ->
                  org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                      PostgresSlotDriver.class,
                      "revokeAndTerminateBackends",
                      jdbc,
                      "ku_role",
                      "kg_schema"))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("interrupted while waiting for role backends");
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void verifyPooledShell_rejectsMissingBackendPid() throws SQLException {
    assertThat(pooledSelfCheckFailure("backendPid", false))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("backend pid missing");
  }

  @Test
  void verifyPooledShell_rejectsFailedSelectOne() throws SQLException {
    assertThat(pooledSelfCheckFailure("selectOne", false))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SELECT 1 failed");
  }

  @Test
  void verifyPooledShell_rejectsIdentityMismatch() throws SQLException {
    assertThat(pooledSelfCheckFailure("identity", false))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("identity/search_path mismatch");
  }

  @Test
  void verifyPooledShell_rejectsMissingSchemaPrivilege() throws SQLException {
    assertThat(pooledSelfCheckFailure("schemaPrivilege", false))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("schema privilege self-check failed");
  }

  @Test
  void verifyPooledShell_rejectsMissingDatabasePrivilege() throws SQLException {
    assertThat(pooledSelfCheckFailure("databasePrivilege", true))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("database privilege self-check failed");
  }

  @Test
  void verifyPooledShell_rejectsResidualRoleSettings() throws SQLException {
    assertThat(pooledSelfCheckFailure("roleSettings", false))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("pooled self-check rejected resource");
  }

  @Test
  void verifyPooledShell_sqlFailureRollsBackAndWraps() throws SQLException {
    assertThat(pooledSelfCheckFailure("sqlFailure", false))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("poolEndpoint self-check connection failed");
  }

  @Test
  void verifyPooledShell_successEmitsDebugLog() throws SQLException {
    assertThat(pooledSelfCheckFailure("success", false)).isNull();
  }

  private Throwable pooledSelfCheckFailure(String mode, boolean databaseCreate)
      throws SQLException {
    InstanceHandle instance =
        new InstanceHandle(
            INSTANCE_NAME,
            "postgresql",
            "18",
            "jdbc:postgresql://ut:5432/kailash",
            null,
            new SlotCredentials("kailash", "kailash", null),
            Map.of(
                InstanceHandle.POOL_ENDPOINT_ATTRIBUTE, "jdbc:postgresql://pooler:6432/kailash"));
    AcquireResult result =
        new AcquireResult(
            new SlotCredentials("role", "secret", null),
            "schema",
            new PgConnection("postgresql", "pooler", 6432, "kailash", null, null),
            "pool-resource",
            0L,
            1L);
    Connection connection = mock(Connection.class);
    Statement statement = mock(Statement.class);
    when(connection.createStatement()).thenReturn(statement);
    ResultSet backendPid = mock(ResultSet.class);
    ResultSet selectOne = mock(ResultSet.class);
    ResultSet identity = mock(ResultSet.class);
    ResultSet schemaPrivilege = mock(ResultSet.class);
    ResultSet databasePrivilege = mock(ResultSet.class);
    for (ResultSet resultSet :
        List.of(backendPid, selectOne, identity, schemaPrivilege, databasePrivilege)) {
      when(resultSet.next()).thenReturn(true);
    }
    when(backendPid.getLong(1)).thenReturn(10L);
    when(selectOne.getInt(1)).thenReturn(1);
    when(identity.getString(1)).thenReturn("identity".equals(mode) ? "other" : "role");
    when(identity.getString(2)).thenReturn("schema");
    when(schemaPrivilege.getBoolean(1)).thenReturn(!"schemaPrivilege".equals(mode));
    when(databasePrivilege.getBoolean(1)).thenReturn(!"databasePrivilege".equals(mode));
    if ("backendPid".equals(mode)) {
      when(backendPid.next()).thenReturn(false);
    } else if ("selectOne".equals(mode)) {
      when(selectOne.next()).thenReturn(false);
    }
    if ("sqlFailure".equals(mode)) {
      when(statement.executeQuery(anyString()))
          .thenThrow(new SQLException("self-check query failed"));
    } else {
      when(statement.executeQuery(anyString()))
          .thenReturn(backendPid, selectOne, identity, schemaPrivilege, databasePrivilege);
    }
    when(jdbc.queryForObject(
            "SELECT count(*) FROM pg_db_role_setting WHERE setrole = ?::regrole",
            Long.class,
            "role"))
        .thenReturn("roleSettings".equals(mode) ? 1L : 0L);
    when(jdbc.queryForObject(
            "SELECT count(*) FROM pg_stat_activity WHERE usename = ? AND pid <> ?",
            Long.class,
            "role",
            10L))
        .thenReturn(0L);
    when(jdbc.queryForObject("SHOW max_prepared_transactions", Long.class)).thenReturn(0L);

    try (MockedStatic<java.sql.DriverManager> driverManager =
        mockStatic(java.sql.DriverManager.class)) {
      driverManager
          .when(
              () ->
                  java.sql.DriverManager.getConnection(
                      "jdbc:postgresql://pooler:6432/kailash", "role", "secret"))
          .thenReturn(connection);
      return catchThrowable(
          () ->
              org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                  driver, "verifyPooledShell", instance, result, databaseCreate));
    }
  }

  private static ShellRequest shell(Slot slot, PgSlotSpec spec) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        PgSpecTranslator.toShellSpec(spec),
        INSTANCE_HANDLE);
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE);
  }

  private static SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new PgConnection("postgresql", "ut", 5432, "kailash", null, null),
        INSTANCE_HANDLE);
  }

  @SuppressWarnings("unchecked")
  private String runAcquireCallback() {
    org.mockito.ArgumentCaptor<org.springframework.jdbc.core.ConnectionCallback<Void>> captor =
        org.mockito.ArgumentCaptor.forClass(org.springframework.jdbc.core.ConnectionCallback.class);
    verify(jdbc, atLeastOnce()).execute(captor.capture());
    var all = captor.getAllValues();
    ConnectionCallback<Void> callback = all.get(all.size() - 1);
    java.sql.Connection connection = mock(java.sql.Connection.class);
    java.sql.Statement statement = mock(java.sql.Statement.class);
    java.util.List<String> sqls = new java.util.concurrent.CopyOnWriteArrayList<>();
    try {
      when(connection.createStatement()).thenReturn(statement);
      when(statement.execute(anyString()))
          .thenAnswer(
              inv -> {
                sqls.add(inv.getArgument(0, String.class));
                return false;
              });
      callback.doInConnection(connection);
    } catch (java.sql.SQLException e) {
      throw new IllegalStateException("acquire callback run failed", e);
    }
    return String.join(";\n", sqls);
  }
}
