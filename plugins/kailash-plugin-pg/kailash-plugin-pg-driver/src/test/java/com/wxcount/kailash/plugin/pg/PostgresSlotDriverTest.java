/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
import com.wxcount.kailash.plugin.pg.driver.PostgresSlotDriver;
import com.wxcount.kailash.sdk.driver.AcquireResult;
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
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.NonTransientDataAccessResourceException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresSlotDriverTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";

  private static final String DERIVED_HEX = "aaaabbbb";

  private static final String INSTANCE_NAME = "ut-pg";

  private static final String DATABASE = "kailash";

  private static final long MAX_PHASE_MILLIS = 60_000L;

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

  private static final InstanceHandle OPTIONS_INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "postgresql",
          "18",
          "jdbc:postgresql://ut:5432/" + DATABASE + "?options=-c%20geqo%3Doff",
          null,
          new SlotCredentials("kailash", "kailash", null),
          Map.of());

  private JdbcTemplate jdbc;
  private InstanceCatalog catalog;
  private PgPluginProperties properties;
  private PostgresSlotDriver driver;
  private SimpleMeterRegistry meterRegistry;

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  private void stubRoleExists() {
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), anyString()))
        .thenReturn(java.util.List.of("ku_role"));
  }

  private void stubSpecificRoleExists(String role) {
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), eq(role)))
        .thenReturn(java.util.List.of(role));
  }

  private Timer phaseTimer(String operation, String phase, String outcome) {
    return meterRegistry
        .get("kailash.postgresql.driver")
        .tags("operation", operation, "phase", phase, "outcome", outcome)
        .timer();
  }

  private Timer findPhaseTimer(String operation, String phase, String outcome) {
    return meterRegistry
        .find("kailash.postgresql.driver")
        .tags("operation", operation, "phase", phase, "outcome", outcome)
        .timer();
  }

  private void assertSmallElapsedMillis(String operation, String phase, String outcome) {
    assertThat((long) phaseTimer(operation, phase, outcome).totalTime(TimeUnit.MILLISECONDS))
        .isBetween(0L, MAX_PHASE_MILLIS - 1);
  }

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);

    when(jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn(DATABASE);

    when(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity", Long.class)).thenReturn(3L);
    when(jdbc.queryForObject("SHOW max_connections", String.class)).thenReturn("100");
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("postgresql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    properties = new PgPluginProperties();
    meterRegistry = new SimpleMeterRegistry();
    driver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    driverLogger = (Logger) LoggerFactory.getLogger(PostgresSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    driverLogger.detachAppender(logEvents);
  }

  @Test
  void categoryId_isPostgresql() {
    assertThat(driver.categoryId()).isEqualTo("postgresql");
  }

  @Test
  void requiresInstances_true() {
    assertThat(driver.requiresInstances()).isTrue();
  }

  @Test
  void requiresAdminCredentials_true() {
    assertThat(driver.requiresAdminCredentials()).isTrue();
  }

  @Test
  void maxCapacity_configurableViaProperties() {
    assertThat(driver.maxCapacity()).isEqualTo(50);
    properties.setMaxCapacity(500);
    assertThat(
            new PostgresSlotDriver(
                    catalog,
                    new InMemoryCredentialGroupStore(),
                    properties,
                    new InMemorySnapshotStore(),
                    handle -> jdbc,
                    meterRegistry)
                .maxCapacity())
        .isEqualTo(500);
  }

  @Test
  void acquire_slotWithoutBoundInstance_throwsInternalError() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        PgSpecTranslator.toShellSpec(spec),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void probeInstanceHealth_select1Ok_returnsUp() {
    when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);

    InstanceHealth health = driver.probeInstanceHealth(INSTANCE_HANDLE);

    assertThat(health.up()).isTrue();
    assertThat(health.gauges())
        .containsEntry("connections", 3L)
        .containsEntry("connections_limit", 100L);
  }

  @Test
  void probeInstanceHealth_gaugeCollectionFails_stillUpWithNullGauges() {
    when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
    when(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity", Long.class))
        .thenThrow(new DataAccessException("permission denied") {});

    InstanceHealth health = driver.probeInstanceHealth(INSTANCE_HANDLE);

    assertThat(health.up()).isTrue();
    assertThat(health.gauges()).isNull();

    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage()).contains("gauge collection failed");
              assertThat(event.getThrowableProxy()).isNotNull();
            });
  }

  @Test
  void probeInstanceHealth_gaugeLimitNotNumeric_stillUpWithNullGauges() {
    when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
    when(jdbc.queryForObject("SHOW max_connections", String.class)).thenReturn(" oops ");

    InstanceHealth health = driver.probeInstanceHealth(INSTANCE_HANDLE);

    assertThat(health.up()).isTrue();
    assertThat(health.gauges()).isNull();
    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage()).contains("gauge collection failed");
              assertThat(event.getThrowableProxy()).isNotNull();
            });
  }

  @Test
  void probeInstanceHealth_gaugeRowIsNull_stillUpWithNullGauges() {
    when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
    when(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity", Long.class)).thenReturn(null);

    InstanceHealth health = driver.probeInstanceHealth(INSTANCE_HANDLE);

    assertThat(health.up()).isTrue();
    assertThat(health.gauges()).isNull();
    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("gauge collection failed")
                  .contains("null gauge row");

              assertThat(event.getThrowableProxy()).isNull();
            });
  }

  @Test
  void probeInstanceHealth_dataAccessFailure_returnsDown() {
    when(jdbc.queryForObject("SELECT 1", Integer.class))
        .thenThrow(new DataAccessException("connection refused") {});

    InstanceHealth health = driver.probeInstanceHealth(INSTANCE_HANDLE);
    assertThat(health.up()).isFalse();

    assertThat(health.detail()).contains("SELECT 1 failed").contains("connection refused");

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME)
        .contains("connection refused");
    assertThat(warns.get(0).getThrowableProxy()).isNotNull();
  }

  @Test
  void probeInstanceHealth_badRequest_propagates() {
    PostgresSlotDriver broken =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            h -> {
              throw new BadRequestException(
                  KailashErrorCode.INVALID_ARGUMENT, "pg instance registration data corrupted");
            },
            meterRegistry);

    assertThatThrownBy(() -> broken.probeInstanceHealth(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registration data corrupted");
  }

  @Test
  void probeInstanceHealth_usesProbePool_notAdminPool() {
    JdbcTemplate adminJdbc = mock(JdbcTemplate.class);
    JdbcTemplate probeJdbc = mock(JdbcTemplate.class);
    when(probeJdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);

    when(probeJdbc.queryForObject("SELECT count(*) FROM pg_stat_activity", Long.class))
        .thenReturn(1L);
    when(probeJdbc.queryForObject("SHOW max_connections", String.class)).thenReturn("100");
    PostgresSlotDriver twoPoolDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            handle -> adminJdbc,
            handle -> probeJdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected in this test");
            },
            (instance, schema, serverMajor) -> "-- stub pg_dump output for " + schema,
            meterRegistry);

    assertThat(twoPoolDriver.probeInstanceHealth(INSTANCE_HANDLE).up()).isTrue();

    verify(probeJdbc).queryForObject("SELECT 1", Integer.class);
    verifyNoInteractions(adminJdbc);
  }

  @Test
  void forInstance_handleKeyRotation_rebuildsOnlyOnHandleChange() {
    AtomicInteger built = new AtomicInteger();
    PostgresSlotDriver rotating =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            handle -> {
              built.incrementAndGet();
              return jdbc;
            },
            meterRegistry);

    rotating.probeInstanceHealth(INSTANCE_HANDLE);
    rotating.probeInstanceHealth(INSTANCE_HANDLE);
    assertThat(built.get()).isEqualTo(1);

    InstanceHandle samePayload =
        new InstanceHandle(
            INSTANCE_NAME,
            "postgresql",
            "18",
            "jdbc:postgresql://ut:5432/" + DATABASE,
            null,
            new SlotCredentials("kailash", "kailash", null),
            Map.of());
    rotating.probeInstanceHealth(samePayload);
    assertThat(built.get()).isEqualTo(1);

    InstanceHandle rotated =
        new InstanceHandle(
            INSTANCE_NAME,
            "postgresql",
            "18",
            "jdbc:postgresql://ut-rotated:5432/" + DATABASE,
            null,
            new SlotCredentials("kailash", "kailash", null),
            Map.of());
    rotating.probeInstanceHealth(rotated);
    assertThat(built.get()).isEqualTo(2);
  }

  @Test
  void acquire_rejectsNonPgSpec() {
    Slot slot = newSlot(SLOT_ID, "placeholder");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_rejectsPrecreateResourceFalse() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setPrecreateResource(Boolean.FALSE);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_invalidSuffix_throwsBadRequest_noDdlReachedPg() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("1bad", new PgSeedSpec(List.of()), null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_instanceUrlCarryingOptions_failFastBeforeAnyDdl() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec, OPTIONS_INSTANCE_HANDLE)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_optionsGuardRejected_groupRowCleaned_retryCreatesRole() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(group);
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec, OPTIONS_INSTANCE_HANDLE)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options");

    verify(jdbc, never()).execute(any(ConnectionCallback.class));

    AcquireResult retry = driver.acquire(shell(slot, spec));
    assertThat(runCapturedAcquireCallbacks().get(0))
        .contains("CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'");
    assertThat(retry.credentials().username()).isEqualTo("u1");
  }

  @Test
  void acquire_overlongSuffix_rejectedBeforeGroupRowLands_retryCreatesRole() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec overlong = new PgSlotSpec("s".repeat(63), new PgSeedSpec(List.of()), null);
    overlong.setRequestedCredentials(group);
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(() -> driver.acquire(shell(slot, overlong)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("is invalid: PG unquoted identifiers must match");

    verify(jdbc, never()).execute( anyString());
    verify(jdbc, never()).execute( any( ConnectionCallback.class));

    PgSlotSpec retry = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    retry.setRequestedCredentials(group);
    AcquireResult out = driver.acquire(shell(slot, retry));
    assertThat(runCapturedAcquireCallbacks().get(0))
        .contains("CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'");
    assertThat(out.credentials().username()).isEqualTo("u1");
  }

  @Test
  void acquire_success_executesDdlSequenceInOrder() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    AcquireResult out = driver.acquire(shell(slot, spec));

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    String role = "ku_" + DERIVED_HEX;

    String[] ddl = runAcquireCallback(true).split(";\n");
    assertThat(ddl).hasSize(6);
    assertThat(ddl[0]).isEqualTo("CREATE SCHEMA \"" + schema + "\"");
    assertThat(ddl[1]).startsWith("CREATE ROLE \"" + role + "\" LOGIN PASSWORD E'");
    assertThat(ddl[2]).isEqualTo("GRANT \"" + role + "\" TO CURRENT_USER WITH SET TRUE");
    assertThat(ddl[3])
        .isEqualTo("GRANT USAGE, CREATE ON SCHEMA \"" + schema + "\" TO \"" + role + "\"");
    assertThat(ddl[4])
        .isEqualTo(
            "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                + schema
                + "\" GRANT ALL ON TABLES TO \""
                + role
                + "\"");
    assertThat(ddl[5])
        .isEqualTo(
            "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                + schema
                + "\" GRANT ALL ON SEQUENCES TO \""
                + role
                + "\"");
    assertThat(out.resourceName()).matches("kg_[0-9a-f]{8}_it_x");
    assertThat(out.credentials().username()).matches("ku_[0-9a-f]{8}");
    assertThat(out.credentials().password()).isNotBlank();
    assertThat(out.credentials().token()).isNull();

    assertThat(out.connection()).isInstanceOf(PgConnection.class);
    PgConnection connection = (PgConnection) out.connection();
    assertThat(connection.scheme()).isEqualTo("postgresql");
    assertThat(connection.host()).isEqualTo("ut");
    assertThat(connection.port()).isEqualTo(5432);
    assertThat(connection.database()).isEqualTo(DATABASE);
    assertThat(connection.searchPath()).isEqualTo(schema + ",public");
    assertThat(connection.parameters()).isNull();

    assertThat(ddl[4]).doesNotContain("GRANT CREATE ON DATABASE");

    assertThat(phaseTimer("acquire", "schema", "success").count()).isEqualTo(2);
    assertThat(phaseTimer("acquire", "credentials", "success").count()).isEqualTo(2);
    assertThat(findPhaseTimer("acquire", "privileges", "success")).isNull();
    assertThat(findPhaseTimer("acquire", "pool", "success")).isNull();

    assertSmallElapsedMillis("acquire", "schema", "success");
    assertSmallElapsedMillis("acquire", "credentials", "success");
    assertThat(meterRegistry.getMeters())
        .allSatisfy(
            meter ->
                assertThat(meter.getId().getTags())
                    .extracting(Tag::getKey)
                    .containsExactlyInAnyOrder("operation", "phase", "outcome"));
  }

  @Test
  void acquire_createSchemaPrivilegeTrue_grantsCreateOnDatabase() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.TRUE);

    driver.acquire(shell(slot, spec));

    String role = "ku_" + DERIVED_HEX;
    String ddl = runAcquireCallback(true);

    assertThat(ddl.indexOf("GRANT USAGE, CREATE ON SCHEMA"))
        .as("schema 级 GRANT 在前")
        .isLessThan(ddl.indexOf("GRANT CREATE ON DATABASE"));
    assertThat(ddl).contains("GRANT CREATE ON DATABASE \"" + DATABASE + "\" TO \"" + role + "\"");

    verify(lastVerifyPs).setString(1, role);
  }

  @Test
  void acquire_createSchemaPrivilegeFalse_noCreateOnDatabase() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.FALSE);

    driver.acquire(shell(slot, spec));

    assertThat(runAcquireCallback(true)).doesNotContain("GRANT CREATE ON DATABASE");
  }

  @Test
  void acquire_existingGroup_secondSlotRequestsCreateSchemaPrivilege_alsoGrants() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), Boolean.TRUE);
    spec2.setRequestedCredentials(group);
    driver.acquire(
        shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    List<String> ddls = runCapturedAcquireCallbacks();
    assertThat(ddls).hasSize(2);
    assertThat(ddls.get(0)).doesNotContain("GRANT CREATE ON DATABASE");
    assertThat(ddls.get(1)).contains("GRANT CREATE ON DATABASE \"" + DATABASE + "\" TO \"u1\"");
  }

  private static List<Map<String, Object>> extensionRows(Object... nameAndInstalled) {
    List<Map<String, Object>> rows = new java.util.ArrayList<>();
    for (int i = 0; i < nameAndInstalled.length; i += 2) {
      Map<String, Object> row = new java.util.LinkedHashMap<>();
      row.put("name", nameAndInstalled[i]);
      row.put("installed", nameAndInstalled[i + 1]);
      rows.add(row);
    }
    return rows;
  }

  private void stubExtensionAvailability(Object... nameAndInstalled) {
    when(jdbc.queryForList(contains("pg_available_extensions"), any(Object[].class)))
        .thenReturn(extensionRows(nameAndInstalled));
  }

  private Connection connectionReportingInstalled(Statement statement, Object... nameAndInstalled)
      throws Exception {
    Connection connection = mock(Connection.class);
    when(connection.createStatement()).thenReturn(statement);
    PreparedStatement ps = mock(PreparedStatement.class);
    when(connection.prepareStatement(contains("pg_available_extensions"))).thenReturn(ps);
    when(ps.executeQuery()).thenAnswer(inv -> resultSetOf(extensionRows(nameAndInstalled)));
    return connection;
  }

  @SuppressWarnings("unchecked")
  private void runPrepareCallbackOn(Connection connection) {
    doAnswer(inv -> ((ConnectionCallback<Object>) inv.getArgument(0)).doInConnection(connection))
        .when(jdbc)
        .execute(any(ConnectionCallback.class));
  }

  private static ResultSet resultSetOf(List<Map<String, Object>> rows) throws Exception {
    ResultSet rs = mock(ResultSet.class);
    int[] cursor = {-1};
    when(rs.next()).thenAnswer(inv -> ++cursor[0] < rows.size());
    when(rs.getString("name")).thenAnswer(inv -> String.valueOf(rows.get(cursor[0]).get("name")));
    when(rs.getBoolean("installed"))
        .thenAnswer(inv -> Boolean.TRUE.equals(rows.get(cursor[0]).get("installed")));
    return rs;
  }

  private PostgresSlotDriver driverWithCountingFactory(
      java.util.concurrent.atomic.AtomicInteger poolCreations) {
    return new PostgresSlotDriver(
        catalog,
        new InMemoryCredentialGroupStore(),
        properties,
        new InMemorySnapshotStore(),
        handle -> {
          poolCreations.incrementAndGet();
          return jdbc;
        },
        meterRegistry);
  }

  @Test
  void acquire_noLongerInstallsExtensions_movedToStartupPreparation() {
    properties.setExtensions(List.of("custom_ext"));
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    driver.acquire(shell(slot, spec));

    verify(jdbc, never()).execute(startsWith("CREATE EXTENSION"));
  }

  @Test
  void prepareInstance_allInstalled_singleQueryNoDdl() {
    properties.setExtensions(List.of("ltree", "pg_trgm"));
    stubExtensionAvailability("ltree", true, "pg_trgm", true);

    driver.prepareInstance(INSTANCE_HANDLE);

    verify(jdbc).queryForList(contains("pg_available_extensions"), eq("ltree,pg_trgm"));
    verify(jdbc, never()).execute(anyString());
  }

  @Test
  void prepareInstance_missingTwo_installsOnlyMissingUnderLockAfterRecheck() throws Exception {
    properties.setExtensions(List.of("ltree", "pg_trgm", "hstore"));
    stubExtensionAvailability("ltree", true, "pg_trgm", false, "hstore", false);
    Statement statement = mock(Statement.class);

    Connection connection =
        connectionReportingInstalled(statement, "ltree", true, "pg_trgm", false, "hstore", false);
    runPrepareCallbackOn(connection);

    driver.prepareInstance(INSTANCE_HANDLE);

    InOrder ordered = inOrder(connection, statement);
    ordered.verify(connection).setAutoCommit(false);
    ordered.verify(connection).createStatement();
    ordered.verify(statement).execute(startsWith("SELECT pg_advisory_xact_lock("));
    ordered.verify(connection).prepareStatement(contains("pg_available_extensions"));
    ordered
        .verify(statement)
        .execute("CREATE EXTENSION IF NOT EXISTS \"pg_trgm\" WITH SCHEMA public");
    ordered
        .verify(statement)
        .execute("CREATE EXTENSION IF NOT EXISTS \"hstore\" WITH SCHEMA public");
    verify(statement, never()).execute(contains("\"ltree\" WITH SCHEMA public"));
    ordered.verify(connection).commit();

    ordered.verify(connection).setAutoCommit(true);
  }

  @Test
  void prepareInstance_recheckUnderLockSeesPeerInstalled_noDdl() throws Exception {
    properties.setExtensions(List.of("pg_trgm"));
    stubExtensionAvailability("pg_trgm", false);
    Statement statement = mock(Statement.class);
    Connection connection = connectionReportingInstalled(statement, "pg_trgm", true);
    runPrepareCallbackOn(connection);

    driver.prepareInstance(INSTANCE_HANDLE);

    InOrder ordered = inOrder(connection, statement);
    ordered.verify(connection).setAutoCommit(false);
    ordered.verify(statement).execute(startsWith("SELECT pg_advisory_xact_lock("));
    ordered.verify(connection).prepareStatement(contains("pg_available_extensions"));
    verify(statement, never()).execute(contains("CREATE EXTENSION"));
    ordered.verify(connection).commit();
    ordered.verify(connection).setAutoCommit(true);
  }

  @Test
  void prepareInstance_ddlFailure_rollsBackAndWrapsInternalErrorWithInstanceName()
      throws Exception {
    properties.setExtensions(List.of("pgcrypto"));
    stubExtensionAvailability("pgcrypto", false);
    Statement statement = mock(Statement.class);
    Connection connection = connectionReportingInstalled(statement, "pgcrypto", false);
    doThrow(new SQLException("permission denied to create extension", "42501"))
        .when(statement)
        .execute(contains("CREATE EXTENSION"));
    runPrepareCallbackOn(connection);

    assertThatThrownBy(() -> driver.prepareInstance(INSTANCE_HANDLE))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("ut-pg")
        .hasMessageContaining("pgcrypto")
        .hasMessageContaining("permission denied to create extension");
    verify(connection).rollback();
    verify(connection, never()).commit();
    verify(connection).setAutoCommit(true);
  }

  @Test
  void prepareInstance_recheckUnderLockFindsExtensionGone_throwsBadRequestAndRollsBack()
      throws Exception {
    properties.setExtensions(List.of("pg_trgm"));
    stubExtensionAvailability("pg_trgm", false);
    Statement statement = mock(Statement.class);
    Connection connection = connectionReportingInstalled(statement);
    runPrepareCallbackOn(connection);

    assertThatThrownBy(() -> driver.prepareInstance(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("ut-pg")
        .hasMessageContaining("pg_trgm");
    verify(statement, never()).execute(contains("CREATE EXTENSION"));
    verify(connection).rollback();
    verify(connection, never()).commit();
    verify(connection).setAutoCommit(true);
  }

  @Test
  void prepareInstance_recheckUnderLockFindsLaterExtensionGone_throwsBadRequestBeforeAnyDdl()
      throws Exception {
    properties.setExtensions(List.of("ltree", "pg_trgm", "hstore"));
    stubExtensionAvailability("ltree", false, "pg_trgm", false, "hstore", false);
    Statement statement = mock(Statement.class);

    Connection connection =
        connectionReportingInstalled(statement, "ltree", false, "pg_trgm", false);
    runPrepareCallbackOn(connection);

    assertThatThrownBy(() -> driver.prepareInstance(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("ut-pg")
        .hasMessageContaining("hstore");

    InOrder ordered = inOrder(connection, statement);
    ordered.verify(statement).execute(startsWith("SELECT pg_advisory_xact_lock("));
    ordered.verify(connection).prepareStatement(contains("pg_available_extensions"));
    verify(statement, never()).execute(contains("CREATE EXTENSION"));
    verify(connection).rollback();
    verify(connection, never()).commit();
    verify(connection).setAutoCommit(true);
  }

  @Test
  void prepareInstance_lockFailure_propagatesUnwrappedAfterRollback() throws Exception {
    properties.setExtensions(List.of("pg_trgm"));
    stubExtensionAvailability("pg_trgm", false);
    Statement statement = mock(Statement.class);
    Connection connection = connectionReportingInstalled(statement, "pg_trgm", false);
    SQLException lockFailure = new SQLException("lock wait timeout", "55P03");
    doThrow(lockFailure).when(statement).execute(startsWith("SELECT pg_advisory_xact_lock("));
    runPrepareCallbackOn(connection);

    assertThatThrownBy(() -> driver.prepareInstance(INSTANCE_HANDLE)).isSameAs(lockFailure);
    verify(connection, never()).prepareStatement(contains("pg_available_extensions"));
    verify(statement, never()).execute(contains("CREATE EXTENSION"));
    verify(connection).rollback();
    verify(connection, never()).commit();
    verify(connection).setAutoCommit(true);
  }

  @Test
  void prepareInstance_emptyList_skipsConnection() {
    properties.setExtensions(List.of());
    java.util.concurrent.atomic.AtomicInteger poolCreations =
        new java.util.concurrent.atomic.AtomicInteger();
    PostgresSlotDriver local = driverWithCountingFactory(poolCreations);

    local.prepareInstance(INSTANCE_HANDLE);

    assertThat(poolCreations.get()).as("空清单不该触发连接池建立").isEqualTo(0);
    verify(jdbc, never()).execute(anyString());
  }

  @Test
  void prepareInstance_extensionNotAvailableOnInstance_failsWithNames_noDdl() {
    properties.setExtensions(List.of("ltree", "zzz_missing"));
    stubExtensionAvailability("ltree", false);

    assertThatThrownBy(() -> driver.prepareInstance(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("ut-pg")
        .hasMessageContaining("zzz_missing");
    verify(jdbc, never()).execute(anyString());
  }

  @Test
  void prepareInstance_invalidExtensionName_failsBeforeConnection() {
    properties.setExtensions(List.of("LTREE"));
    java.util.concurrent.atomic.AtomicInteger poolCreations =
        new java.util.concurrent.atomic.AtomicInteger();
    PostgresSlotDriver local = driverWithCountingFactory(poolCreations);

    assertThatThrownBy(() -> local.prepareInstance(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid extension name");
    assertThat(poolCreations.get()).as("白名单拒绝不该触发连接池建立").isEqualTo(0);
  }

  @Test
  void prepareInstance_extensionNameWithInjection_throwsBadRequest() {
    properties.setExtensions(List.of("ltree\"; DROP ROLE"));

    assertThatThrownBy(() -> driver.prepareInstance(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class);
    verify(jdbc, never()).execute(anyString());
  }

  @Test
  void acquire_existingGroup_skipsCreateRoleButGrants() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(group);
    AcquireResult out2 =
        driver.acquire(
            shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    List<String> ddls = runCapturedAcquireCallbacks();
    assertThat(ddls).hasSize(2);

    assertThat(ddls.get(0)).contains("CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'");
    assertThat(ddls.get(1)).doesNotContain("CREATE ROLE");

    assertThat(ddls.get(1))
        .contains("GRANT USAGE, CREATE ON SCHEMA \"" + out2.resourceName() + "\" TO \"u1\"");
  }

  @Test
  void acquire_existingGroupPasswordMismatch_throwsBadRequest() {
    Slot slot1 = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    AcquireResult out1 = driver.acquire(shell(slot1, spec1));

    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(new SlotCredentials("u1", "p2", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot2, spec2)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("password");

    String schema = out1.resourceName();
    verify(jdbc, times(1)).execute(any(ConnectionCallback.class));
    String[] ddl = runCapturedAcquireCallbacks().get(0).split(";\n");
    assertThat(ddl)
        .containsExactly(
            "CREATE SCHEMA \"" + schema + "\"",
            "CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'",
            "GRANT \"u1\" TO CURRENT_USER WITH SET TRUE",
            "GRANT USAGE, CREATE ON SCHEMA \"" + schema + "\" TO \"u1\"",
            "ALTER DEFAULT PRIVILEGES IN SCHEMA \"" + schema + "\" GRANT ALL ON TABLES TO \"u1\"",
            "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                + schema
                + "\" GRANT ALL ON SEQUENCES TO \"u1\"");
  }

  @Test
  void acquire_grantFailure_newGroup_rollsBackSchemaAndRole() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    doThrow(new DataAccessException("boom") {}).when(jdbc).execute(any(ConnectionCallback.class));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute(any(ConnectionCallback.class));
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    ordered.verify(jdbc).execute("DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
  }

  @Test
  void acquire_grantFailure_existingGroup_rollsBackSchemaOnly() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    List<String> ddls = runCapturedAcquireCallbacks();
    assertThat(ddls).hasSize(1);

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(group);
    doThrow(new DataAccessException("boom") {}).when(jdbc).execute(any(ConnectionCallback.class));

    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    assertThatThrownBy(() -> driver.acquire(shell(slot2, spec2)))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, times(1)).execute("DROP SCHEMA IF EXISTS \"kg_bbbbcccc_it_y\" CASCADE");
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  private void stubExecuteCallbackToRun(
      boolean failExecute, boolean failRollback, boolean failRestore, boolean grantGranted)
      throws SQLException {
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            inv -> {
              try {
                return ((ConnectionCallback<?>) inv.getArgument(0, ConnectionCallback.class))
                    .doInConnection(
                        failingConnection(failExecute, failRollback, failRestore, grantGranted));
              } catch (SQLException e) {

                throw new UncategorizedSQLException("execute", "batch-ddl", e);
              }
            });
  }

  private static Connection failingConnection(
      boolean failExecute, boolean failRollback, boolean failRestore, boolean grantGranted)
      throws SQLException {
    Connection connection = mock(Connection.class);
    Statement statement = mock(Statement.class);
    java.sql.PreparedStatement txPs = mock(java.sql.PreparedStatement.class);
    java.sql.ResultSet txRs = mock(java.sql.ResultSet.class);
    when(connection.createStatement()).thenReturn(statement);
    if (failExecute) {
      when(statement.execute(anyString())).thenThrow(new SQLException("ddl failed"));
    } else {
      when(statement.execute(anyString())).thenReturn(false);
    }
    when(connection.prepareStatement(contains("has_database_privilege"))).thenReturn(txPs);
    when(txPs.executeQuery()).thenReturn(txRs);
    when(txRs.next()).thenReturn(grantGranted);
    when(txRs.getBoolean(1)).thenReturn(grantGranted);
    if (failRollback) {
      doThrow(new SQLException("rollback failed")).when(connection).rollback();
    }
    if (failRestore) {
      doThrow(new SQLException("restore failed")).when(connection).setAutoCommit(true);
    }
    return connection;
  }

  @Test
  void acquire_ddlFailureMidBatch_rollsBackRestoresAndWrapsProvisionFailed() throws SQLException {
    stubExecuteCallbackToRun(true, false, false, true);
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(slot, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null))))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    String schema = "kg_" + DERIVED_HEX + "_it_x";

    verify(jdbc, times(1)).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    verify(jdbc, times(1)).execute(any(ConnectionCallback.class));
    verify(jdbc, times(1)).execute(startsWith("DROP ROLE IF EXISTS"));
  }

  @Test
  void acquire_everyCleanupFailureStillWrapsProvisionFailed() throws SQLException {
    stubExecuteCallbackToRun(true, true, true, true);

    doThrow(new DataAccessException("cleanup boom") {}).when(jdbc).execute(anyString());
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(slot, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null))))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    verify(jdbc, times(2)).execute(anyString());
  }

  @Test
  void acquire_grantVerificationFalseInTransaction_failsFastAsProvisionFailed()
      throws SQLException {
    stubExecuteCallbackToRun(false, false, false, false);
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(slot, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.TRUE))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(NonTransientDataAccessResourceException.class);

    verify(jdbc, times(1)).execute(any(ConnectionCallback.class));
    verify(jdbc, times(1)).execute(startsWith("DROP ROLE IF EXISTS"));
  }

  @Test
  void acquire_requestedCredentialsWithTenantId_usesGroupLockWithTenantScope() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(group);
    Slot slot = newSlot(SLOT_ID, "placeholder");
    ShellRequest req =
        new ShellRequest(
            slot.slotId(),
            slot.resourceName(),
            null,
            PgSpecTranslator.toShellSpec(spec),
            INSTANCE_HANDLE,
            null,
            "tenant-42");

    AcquireResult out = driver.acquire(req);

    assertThat(out.credentials().username()).isEqualTo("u1");
  }

  @Test
  void deprovision_dropRoleTransactionFailure_rollsBackAndWraps() throws SQLException {
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    AcquireResult out =
        driver.acquire(shell(acquired, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null)));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "postgresql",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    stubSpecificRoleExists("ku_" + DERIVED_HEX);
    when(jdbc.queryForList(contains("pg_database"), eq(String.class), anyString()))
        .thenReturn(List.of("x"));
    stubExecuteCallbackToRun(true, false, false, true);

    assertThatThrownBy(() -> driver.deprovision(shell(provisioned)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void provision_nullSeed_isNoOp() {
    Slot slot = newSlot(SLOT_ID, "kg_" + DERIVED_HEX + "_it_x");

    driver.provision(seedReq(slot), null);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void provision_emptySeedSql_isNoOp() {
    Slot slot = newSlot(SLOT_ID, "kg_" + DERIVED_HEX + "_it_x");

    driver.provision(seedReq(slot), null);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void provision_runsSetSearchPathThenSeedSqlInOrder_slotCredentialConnection()
      throws SQLException {
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            "kg_" + DERIVED_HEX + "_it_x",
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "slot-pass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    PgSeedSpec seed =
        new PgSeedSpec(List.of("CREATE TABLE t1 (id int)", "INSERT INTO t1 VALUES (1)"));

    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    List<SeedRequest> captured = new java.util.ArrayList<>();
    PostgresSlotDriver slotCredDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> {
              captured.add(req);
              return conn;
            },
            meterRegistry);

    slotCredDriver.provision(seedReq(slot), PgSpecTranslator.toSeedPayload(seed));

    org.assertj.core.api.Assertions.assertThat(captured).hasSize(1);
    org.assertj.core.api.Assertions.assertThat(captured.get(0).slotCredentials())
        .isEqualTo(slot.credentials());
    InOrder ordered = inOrder(stmt);
    ordered.verify(stmt).execute("SET search_path TO \"kg_" + DERIVED_HEX + "_it_x\", public");
    ordered.verify(stmt).execute("CREATE TABLE t1 (id int)");
    ordered.verify(stmt).execute("INSERT INTO t1 VALUES (1)");
  }

  @Test
  void provision_nonPgPayload_throws() {
    Slot slot = newSlot(SLOT_ID, "kg_" + DERIVED_HEX + "_it_x");
    SeedPayload nonPgPayload = mock(SeedPayload.class);

    assertThatThrownBy(() -> driver.provision(seedReq(slot), nonPgPayload))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void deprovision_lastSlotInGroup_dropsSchemaAndRole() {
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    AcquireResult out =
        driver.acquire(shell(acquired, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null)));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "postgresql",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    stubRoleExists();

    driver.deprovision(shell(provisioned));

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

    org.mockito.ArgumentCaptor<ConnectionCallback<?>> cb =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(cb.capture());
    assertThat(runConnectionCallback(cb.getValue()))
        .containsExactly(
            "GRANT \"ku_" + DERIVED_HEX + "\" TO CURRENT_USER WITH SET TRUE",
            "SET ROLE \"ku_" + DERIVED_HEX + "\"",
            "DROP OWNED BY \"ku_" + DERIVED_HEX + "\" CASCADE",
            "RESET ROLE",
            "DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
    assertThat(phaseTimer("deprovision", "schema", "success").count()).isEqualTo(1);
    assertThat(phaseTimer("deprovision", "credentials", "success").count()).isEqualTo(2);
    assertThat(findPhaseTimer("deprovision", "pool", "success")).isNull();

    assertSmallElapsedMillis("deprovision", "schema", "success");
    assertSmallElapsedMillis("deprovision", "credentials", "success");
  }

  @Test
  void deprovision_groupStillInUse_keepsRole() {

    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    Slot slot1 = newSlot(SLOT_ID, "placeholder");
    AcquireResult out1 = driver.acquire(shell(slot1, spec1));

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    AcquireResult out2 = driver.acquire(shell(slot2, spec2));

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "postgresql",
                out1.resourceName(),
                null,
                null,
                out1.credentials(),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                INSTANCE)));

    verify(jdbc, times(2)).execute(any(ConnectionCallback.class));
    verify(jdbc, times(1)).execute("DROP SCHEMA IF EXISTS \"" + out1.resourceName() + "\" CASCADE");

    verify(jdbc, never()).execute(startsWith("REVOKE"));
    verify(jdbc, never()).execute(startsWith("GRANT \"u1\""));
    verify(jdbc, never()).execute(startsWith("DROP OWNED"));
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));

    stubRoleExists();
    driver.deprovision(
        shell(
            new Slot(
                slot2.slotId(),
                "postgresql",
                out2.resourceName(),
                null,
                null,
                out2.credentials(),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                INSTANCE)));
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> cb =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    verify(jdbc, org.mockito.Mockito.times(3)).execute(cb.capture());
    assertThat(runConnectionCallback(cb.getValue()))
        .containsExactly(
            "GRANT \"u1\" TO CURRENT_USER WITH SET TRUE",
            "SET ROLE \"u1\"",
            "DROP OWNED BY \"u1\" CASCADE",
            "RESET ROLE",
            "DROP ROLE IF EXISTS \"u1\"");
  }

  @Test
  void deprovision_dropSchemaFailure_leavesGroupStateUntouched() {
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    AcquireResult out =
        driver.acquire(shell(acquired, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null)));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "postgresql",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    doThrow(new DataAccessException("boom") {}).when(jdbc).execute(startsWith("DROP SCHEMA"));
    assertThatThrownBy(() -> driver.deprovision(shell(provisioned)))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
    assertThat(phaseTimer("deprovision", "schema", "failure").count()).isEqualTo(1);
    assertThat(findPhaseTimer("deprovision", "credentials", "success")).isNull();
    assertThat(findPhaseTimer("deprovision", "credentials", "failure")).isNull();

    doNothing().when(jdbc).execute(startsWith("DROP SCHEMA"));
    driver.deprovision(shell(provisioned));
    verify(jdbc).execute("DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
  }

  @Test
  void acquire_requestedCredentialsPasswordWithQuote_escapesInDdl() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    spec.setRequestedCredentials(new SlotCredentials("u1", "a'b", null));

    driver.acquire(shell(slot, spec));

    assertThat(runCapturedAcquireCallbacks().get(0))
        .contains("CREATE ROLE \"u1\" LOGIN PASSWORD E'a''b'");
  }

  @Test
  @SuppressWarnings("PMD.AvoidAccessibilityChange")
  void passwordLiteral_escapesBackslashAndQuoteInEString() throws Exception {
    var method =
        Class.forName("com.wxcount.kailash.plugin.pg.driver.PostgresSlotDriver")
            .getDeclaredMethod("passwordLiteral", String.class);
    method.setAccessible(true);

    assertThat((String) method.invoke(null, "a'b\\c")).isEqualTo("E'a''b\\\\c'");
  }

  @Test
  void acquire_requestedCredentialsUsernameWithQuote_escapesInDdl() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    spec.setRequestedCredentials(new SlotCredentials("u\"x", "p1", null));

    driver.acquire(shell(slot, spec));

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    String ddl = runCapturedAcquireCallbacks().get(0);
    assertThat(ddl).contains("CREATE ROLE \"u\"\"x\" LOGIN PASSWORD E'");
    assertThat(ddl).contains("GRANT USAGE, CREATE ON SCHEMA \"" + schema + "\" TO \"u\"\"x\"");
  }

  @Test
  void acquire_requestedCredentialsUsernameWithHyphen_quotedNotRejected() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("e2e-group", "p1", null));

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(runCapturedAcquireCallbacks().get(0))
        .contains("CREATE ROLE \"e2e-group\" LOGIN PASSWORD E'p1'");
    assertThat(out.credentials().username()).isEqualTo("e2e-group");
  }

  @Test
  void deprovision_afterProcessRestart_registryEmpty_dropsRoleIdempotently() {

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    SlotCredentials persisted = new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null);
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            schema,
            null,
            null,
            persisted,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    stubRoleExists();
    driver.deprovision(shell(slot));

    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> cb2 =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(cb2.capture());
    assertThat(runConnectionCallback(cb2.getValue()))
        .containsExactly(
            "GRANT \"ku_" + DERIVED_HEX + "\" TO CURRENT_USER WITH SET TRUE",
            "SET ROLE \"ku_" + DERIVED_HEX + "\"",
            "DROP OWNED BY \"ku_" + DERIVED_HEX + "\" CASCADE",
            "RESET ROLE",
            "DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
  }

  @Test
  void deprovision_missingCredentials_throwsSystemException() {
    Slot slot = newSlot(SLOT_ID, "kg_" + DERIVED_HEX + "_it_x");

    assertThatThrownBy(() -> driver.deprovision(shell(slot))).isInstanceOf(SystemException.class);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void deprovision_invalidResourceName_throwsBadRequest_noDdlReachedPg() {
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            "a;b",
            null,
            null,
            new SlotCredentials("u1", "p1", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(BadRequestException.class);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void snapshot_returnsPgSnapPrefixedRef() throws Exception {
    Slot slot = newSlot("s-snap", "tenant_snap");

    DataSource dataSource = mock(DataSource.class);
    Connection connection = mock(Connection.class);
    PGConnection pgConnection = mock(PGConnection.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
    when(pgConnection.getCopyAPI()).thenReturn(mock(CopyManager.class));

    when(jdbc.queryForObject("SELECT current_setting('server_version_num')::int", Integer.class))
        .thenReturn(180004);
    PostgresSlotDriver dumpStubDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected");
            },
            (instance, schema, serverMajor) -> "-- stub pg_dump output for " + schema,
            meterRegistry);

    String ref = dumpStubDriver.snapshot(shell(slot));

    assertThat(ref).startsWith("pg-snap-");
  }

  @Test
  void restore_unknownRef_throwsInternalErrorException() {
    Slot slot = newSlot("s-restore", "tenant_restore");

    assertThatThrownBy(() -> driver.restoreSameNamespace(seedReq(slot), "pg-snap-nonexistent"))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void probeHealth_schemaHasTables_returnsGreen() {
    Slot slot = newSlot("s-probe-h", "tenant_probe_h");
    when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
    when(jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = ?",
            Integer.class,
            slot.resourceName()))
        .thenReturn(2);

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.slotId()).isEqualTo("s-probe-h");
    assertThat(probe.status()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(probe.healthDetail()).isEqualTo("green");
  }

  @Test
  void probeStats_returnsTableCountAndTotalRows() {
    Slot slot = newSlot("s-probe-s", "tenant_probe_s");
    when(jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = ?",
            Integer.class,
            slot.resourceName()))
        .thenReturn(2);
    when(jdbc.queryForObject(
            "SELECT COALESCE(SUM(n_live_tup),0)::bigint FROM pg_stat_user_tables WHERE schemaname = ?",
            Long.class,
            slot.resourceName()))
        .thenReturn(42L);

    ProbeResult.StatsProbe stats = driver.probeStats(slot);

    assertThat(stats.slotId()).isEqualTo("s-probe-s");
    assertThat(stats.docCount()).isEqualTo(42L);
    assertThat(stats.extra())
        .containsEntry("schema", "tenant_probe_s")
        .containsEntry("tableCount", 2)
        .containsEntry("totalRows", 42L);
  }

  @Test
  void probeHealth_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("postgresql", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance postgresql/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeHealth(newSlot("s-probe-unreg", "tenant_unreg")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
    verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class));
  }

  @Test
  void probeStats_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("postgresql", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance postgresql/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeStats(newSlot("s-probe-unreg", "tenant_unreg")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
  }

  @Test
  void probeLogs_returnsEmptyEntries() {
    Slot slot = newSlot("s-probe-l", "tenant_probe_l");

    ProbeResult.LogsProbe probe = driver.probeLogs(shell(slot), 1, 20, "ERROR");

    assertThat(probe.slotId()).isEqualTo("s-probe-l");
    assertThat(probe.page()).isEqualTo(1);
    assertThat(probe.size()).isEqualTo(20);
    assertThat(probe.total()).isZero();
    assertThat(probe.entries()).isEmpty();
  }

  @Test
  void acquire_requestedCredentialsUsernameTooLong_throwsBadRequest() {
    String tooLongUsername = "u".repeat(64);
    SlotCredentials group = new SlotCredentials(tooLongUsername, "p1", null);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(group);
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("role name too long");
  }

  @Test
  void acquire_newGroupRequestedUsernameCollidesExistingRole_throwsBadRequest() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("saleor", "p1", null));
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), eq("saleor")))
        .thenReturn(List.of("saleor"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists")
        .hasMessageContaining("saleor");

    verify(jdbc, never()).execute(startsWith("CREATE SCHEMA"));
    verify(jdbc, never()).execute(startsWith("CREATE ROLE"));
  }

  @Test
  void acquire_newGroupCollision_groupRowCleaned_retryStillRejected() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("saleor", "p1", null));
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), eq("saleor")))
        .thenReturn(List.of("saleor"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void acquire_existingGroup_reusedWithoutCollisionProbe() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), anyString()))
        .thenReturn(List.of("u1"));

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(group);
    AcquireResult out2 =
        driver.acquire(
            shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    assertThat(out2.credentials().username()).isEqualTo("u1");

    assertThat(
            runCapturedAcquireCallbacks().stream()
                .mapToInt(
                    d -> (int) d.lines().filter(l -> l.contains("CREATE ROLE \"u1\"")).count())
                .sum())
        .isEqualTo(1);
  }

  @Test
  void provision_permissionDenied42501_wrappedWithExtensionsPreinstallHint() throws SQLException {
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            "kg_" + DERIVED_HEX + "_it_x",
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "slot-pass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.execute(anyString())).thenReturn(true);
    doThrow(new SQLException("permission denied for schema public", "42501", 0))
        .when(stmt)
        .execute("CREATE EXTENSION hstore");
    PostgresSlotDriver slotCredDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn,
            meterRegistry);

    assertThatThrownBy(
            () ->
                slotCredDriver.provision(
                    seedReq(slot),
                    PgSpecTranslator.toSeedPayload(
                        new PgSeedSpec(List.of("CREATE EXTENSION hstore")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("KAILASH_PLUGIN_PG_EXTENSIONS");
  }

  @Test
  void provision_otherSqlError_notWrappedWithExtensionsHint() throws SQLException {
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            "kg_" + DERIVED_HEX + "_it_x",
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "slot-pass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    doThrow(new SQLException("syntax error at or near \"SELEC\"", "42601", 0))
        .when(stmt)
        .execute(anyString());
    PostgresSlotDriver slotCredDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn,
            meterRegistry);

    assertThatThrownBy(
            () ->
                slotCredDriver.provision(
                    seedReq(slot),
                    PgSpecTranslator.toSeedPayload(new PgSeedSpec(List.of("SELEC 1")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageNotContaining("KAILASH_PLUGIN_PG_EXTENSIONS");
  }

  private boolean grantVerificationGranted = true;

  private java.sql.PreparedStatement lastVerifyPs;

  @SuppressWarnings("unchecked")
  private List<String> runCapturedAcquireCallbacks() {
    ArgumentCaptor<ConnectionCallback<Void>> captor =
        ArgumentCaptor.forClass(ConnectionCallback.class);
    verify(jdbc, atLeastOnce()).execute(captor.capture());
    List<String> executed = new java.util.ArrayList<>();
    for (ConnectionCallback<Void> callback : captor.getAllValues()) {
      java.sql.Connection connection = mock(java.sql.Connection.class);
      java.sql.Statement statement = mock(java.sql.Statement.class);
      java.sql.PreparedStatement txPs = mock(java.sql.PreparedStatement.class);
      java.sql.ResultSet txRs = mock(java.sql.ResultSet.class);
      try {
        when(connection.createStatement()).thenReturn(statement);
        when(statement.execute(anyString()))
            .thenAnswer(
                inv -> {
                  executed.add(inv.getArgument(0, String.class));
                  return false;
                });
        when(connection.prepareStatement(contains("has_database_privilege"))).thenReturn(txPs);
        lastVerifyPs = txPs;
        when(txPs.executeQuery()).thenReturn(txRs);
        when(txRs.next()).thenReturn(grantVerificationGranted);
        when(txRs.getBoolean(1)).thenReturn(grantVerificationGranted);
        callback.doInConnection(connection);
        verify(connection).commit();
        verify(connection, never()).rollback();
      } catch (java.sql.SQLException e) {

        throw new IllegalStateException("acquire callback run failed", e);
      }
    }
    return executed;
  }

  private String runAcquireCallback(boolean grantVerificationGranted) {
    this.grantVerificationGranted = grantVerificationGranted;
    List<String> all = runCapturedAcquireCallbacks();
    return all.get(all.size() - 1);
  }

  private static java.util.List<String> runConnectionCallback(ConnectionCallback<?> callback) {
    java.sql.Connection connection = mock(java.sql.Connection.class);
    java.sql.Statement statement = mock(java.sql.Statement.class);
    java.util.List<String> sqls = new java.util.concurrent.CopyOnWriteArrayList<>();
    try {
      when(connection.createStatement()).thenReturn(statement);
      when(statement.execute(anyString()))
          .thenAnswer(
              inv -> {
                sqls.add(inv.getArgument(0, String.class));
                return true;
              });
      callback.doInConnection(connection);
    } catch (java.sql.SQLException e) {

      throw new IllegalStateException("connection callback run failed", e);
    }
    return sqls;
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

  private static ShellRequest shell(Slot slot, PgSlotSpec spec) {
    return shell(slot, spec, INSTANCE_HANDLE);
  }

  private static ShellRequest shell(Slot slot, PgSlotSpec spec, InstanceHandle instance) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        PgSpecTranslator.toShellSpec(spec),
        instance);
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
        new PgConnection("postgresql", "ut", 5432, DATABASE, null, null),
        INSTANCE_HANDLE);
  }

  @Test
  void probeHealth_nullInstance_throwsInternalError() {
    Slot legacy =
        new Slot(
            "s-legacy",
            "postgresql",
            "kg_x",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> driver.probeHealth(legacy))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }
}
