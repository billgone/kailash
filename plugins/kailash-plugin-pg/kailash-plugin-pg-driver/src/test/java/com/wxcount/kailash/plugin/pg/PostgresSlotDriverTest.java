/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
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
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.cumulative.CumulativeTimer;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.micrometer.core.instrument.distribution.pause.PauseDetector;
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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostgresSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(PostgresSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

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
  private InMemoryCredentialGroupMembership groupMembership;
  private SimpleMeterRegistry meterRegistry;

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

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
    stubBackendsGone();

    when(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity", Long.class)).thenReturn(3L);
    when(jdbc.queryForObject("SHOW max_connections", String.class)).thenReturn("100");
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("postgresql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    properties = new PgPluginProperties();
    meterRegistry = new SimpleMeterRegistry();
    groupMembership = new InMemoryCredentialGroupMembership();
    driver =
        new PostgresSlotDriver(
            catalog,
            groupMembership,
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
                    new InMemoryCredentialGroupMembership(),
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
            new InMemoryCredentialGroupMembership(),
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
            new InMemoryCredentialGroupMembership(),
            properties,
            new InMemorySnapshotStore(),
            handle -> adminJdbc,
            handle -> probeJdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected in this test");
            },
            (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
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
            new InMemoryCredentialGroupMembership(),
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
  void acquire_optionsGuardRejected_abandonFailureSuppressed() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "u1", "p1"));
    SystemException leaveFailure =
        new SystemException(SystemErrorCode.ILLEGAL_STATE, "leave failed");
    doThrow(leaveFailure).when(membership).leave(1L, SLOT_ID, false);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, OPTIONS_INSTANCE_HANDLE)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options")
        .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(leaveFailure));
    verify(membership).leave(1L, SLOT_ID, false);
    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.ERROR);
              assertThat(event.getFormattedMessage()).contains("leave after failure failed");
            });
  }

  @Test
  void acquire_newGroupCollision_abandonFailureSuppressed() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "saleor", "p1"));
    SystemException leaveFailure =
        new SystemException(SystemErrorCode.ILLEGAL_STATE, "leave failed");
    doThrow(leaveFailure).when(membership).leave(1L, SLOT_ID, false);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("saleor", "p1", null));
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), eq("saleor")))
        .thenReturn(List.of("saleor"));

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists")
        .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(leaveFailure));
    verify(membership).leave(1L, SLOT_ID, false);
    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.ERROR);
              assertThat(event.getFormattedMessage()).contains("leave after failure failed");
            });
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
  void acquire_sharedGroupWithoutRequestedCredentials_usesServerPassword() {
    ShellRequest base =
        shell(
            newSlot(SLOT_ID, "placeholder"),
            new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null));
    ShellRequest shared =
        new ShellRequest(
            base.slotId(),
            base.resourceName(),
            base.slotUsername(),
            base.spec(),
            base.instance(),
            base.consumerSpec(),
            base.tenantId(),
            1L);

    AcquireResult out = driver.acquire(shared);

    assertThat(out.credentials().username()).isEqualTo("u1");
    assertThat(out.credentials().password()).isNotBlank();
    assertThat(groupMembership.events()).contains("join:1:" + SLOT_ID + ":CREATE");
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
    assertThat(ddl[2])
        .isEqualTo("GRANT \"" + role + "\" TO CURRENT_USER WITH SET TRUE, INHERIT FALSE");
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
  void acquire_createSchemaPrivilegeTrue_escapesDatabaseIdentifier() throws Exception {
    String databaseWithQuote = "kailash\"db";
    when(jdbc.queryForObject("SELECT current_database()", String.class))
        .thenReturn(databaseWithQuote);
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.TRUE);

    driver.acquire(shell(slot, spec));

    assertThat(runAcquireCallback(true))
        .contains("GRANT CREATE ON DATABASE \"kailash\"\"db\" TO \"ku_" + DERIVED_HEX + "\"");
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
        new InMemoryCredentialGroupMembership(),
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
  void acquire_invalidEndpointAfterGroupJoin_leavesGroupAndRethrows() {
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    driver.acquire(shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE));
    InstanceHandle invalid =
        new InstanceHandle(
            INSTANCE_HANDLE.name(),
            INSTANCE_HANDLE.category(),
            INSTANCE_HANDLE.version(),
            "not-a-jdbc-url",
            null,
            INSTANCE_HANDLE.adminCredentials(),
            INSTANCE_HANDLE.attributes());

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shellWithGroup(
                        newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"),
                        spec,
                        invalid)))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class);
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
            "CREATE ROLE \"u1\" LOGIN PASSWORD E'p1' CONNECTION LIMIT 10",
            "GRANT \"u1\" TO CURRENT_USER WITH SET TRUE, INHERIT FALSE",
            "GRANT USAGE, CREATE ON SCHEMA \"" + schema + "\" TO \"u1\"",
            "ALTER DEFAULT PRIVILEGES IN SCHEMA \"" + schema + "\" GRANT ALL ON TABLES TO \"u1\"",
            "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                + schema
                + "\" GRANT ALL ON SEQUENCES TO \"u1\"");
  }

  @Test
  void acquire_rollbackGroupRowMissing_dropsRole() throws SQLException {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "u1", "p1"));
    doThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, "gone"))
        .when(membership)
        .leave(1L, SLOT_ID, true);
    PostgresSlotDriver rollbackDriver =
        new PostgresSlotDriver(
            catalog, membership, properties, new InMemorySnapshotStore(), h -> jdbc, meterRegistry);
    stubExecuteCallbackCommitFailure();
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(
            () ->
                rollbackDriver.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isInstanceOf(InternalErrorException.class);
    verify(jdbc).execute("DROP ROLE IF EXISTS \"u1\"");
  }

  @Test
  void acquire_commitFailure_newGroup_rollsBackSchemaAndRole() throws SQLException {
    String role = "ku_" + DERIVED_HEX;
    String schema = "kg_" + DERIVED_HEX + "_it_x";

    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), eq(role)))
        .thenReturn(List.<String>of(), List.of(role));
    when(jdbc.queryForList(
            eq("SELECT 1 FROM pg_namespace WHERE nspname = ?"), eq(String.class), eq(schema)))
        .thenReturn(List.of("1"));
    Connection connection = failingConnection(false, false, false, true);
    Statement statement = mock(Statement.class);
    when(connection.createStatement()).thenReturn(statement);
    List<String> executedSql = new java.util.ArrayList<>();
    when(statement.execute(anyString()))
        .thenAnswer(
            invocation -> {
              executedSql.add(invocation.getArgument(0));
              return false;
            });
    AtomicInteger commits = new AtomicInteger();
    doAnswer(
            invocation -> {
              if (commits.incrementAndGet() == 1) {
                throw new SQLException("commit failed");
              }
              return null;
            })
        .when(connection)
        .commit();
    stubExecuteCallbackToRun(connection);
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    InOrder ordered = inOrder(connection, statement, jdbc);
    ordered.verify(jdbc).execute(any(ConnectionCallback.class));
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> revokeCb =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(revokeCb.capture());
    ordered.verify(statement).execute("ALTER ROLE \"" + role + "\" NOLOGIN");
    ordered
        .verify(statement)
        .execute("REVOKE ALL PRIVILEGES ON SCHEMA \"" + schema + "\" FROM \"" + role + "\"");
    ordered.verify(connection).commit();
    ordered
        .verify(jdbc)
        .queryForList("SELECT pid FROM pg_stat_activity WHERE usename = ?", Long.class, role);
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> dropRoleCb =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(dropRoleCb.capture());
    assertThat(executedSql)
        .containsSubsequence(
            "ALTER ROLE \"" + role + "\" NOLOGIN",
            "REVOKE ALL PRIVILEGES ON SCHEMA \"" + schema + "\" FROM \"" + role + "\"",
            "GRANT \"" + role + "\" TO CURRENT_USER WITH SET TRUE, INHERIT FALSE",
            "SET ROLE \"" + role + "\"",
            "DROP OWNED BY \"" + role + "\" CASCADE",
            "RESET ROLE",
            "DROP ROLE IF EXISTS \"" + role + "\"");
  }

  @Test
  void acquire_commitFailure_revokeFailure_skipsSchemaAndRoleDrop() throws SQLException {
    String role = "ku_" + DERIVED_HEX;
    String schema = "kg_" + DERIVED_HEX + "_it_x";
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), eq(role)))
        .thenReturn(List.<String>of(), List.of(role));
    when(jdbc.queryForList(
            eq("SELECT 1 FROM pg_namespace WHERE nspname = ?"), eq(String.class), eq(schema)))
        .thenReturn(List.of("1"));

    Connection acquireConnection = failingConnection(false, false, false, true);
    AtomicInteger commits = new AtomicInteger();
    doAnswer(
            invocation -> {
              if (commits.incrementAndGet() == 1) {
                throw new SQLException("commit failed");
              }
              return null;
            })
        .when(acquireConnection)
        .commit();
    Connection revokeConnection = mock(Connection.class);
    Statement revokeStatement = mock(Statement.class);
    when(revokeConnection.createStatement()).thenReturn(revokeStatement);
    when(revokeStatement.execute(anyString())).thenThrow(new SQLException("revoke failed"));
    AtomicInteger callbackCount = new AtomicInteger();
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            invocation -> {
              ConnectionCallback<?> callback = invocation.getArgument(0);
              Connection selected =
                  callbackCount.incrementAndGet() == 1 ? acquireConnection : revokeConnection;
              try {
                return callback.doInConnection(selected);
              } catch (SQLException e) {
                throw new UncategorizedSQLException("execute", "rollback", e);
              }
            });
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.PROVISION_FAILED);
              assertThat(e.getCause()).isInstanceOf(DataAccessException.class);
              assertThat(e.getCause().getSuppressed())
                  .anySatisfy(
                      suppressed ->
                          assertThat(suppressed)
                              .isInstanceOf(DataAccessException.class)
                              .hasMessageContaining("revoke failed"));
            });
    verify(jdbc, times(2)).execute(any(ConnectionCallback.class));
    verify(jdbc, never()).execute(startsWith("DROP SCHEMA"));
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
    verify(jdbc, never())
        .queryForList("SELECT pid FROM pg_stat_activity WHERE usename = ?", Long.class, role);
  }

  @Test
  void acquire_commitFailure_existingGroup_rollsBackSchemaOnly() throws SQLException {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    List<String> ddls = runCapturedAcquireCallbacks();
    assertThat(ddls).hasSize(1);

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(group);
    stubExecuteCallbackCommitFailure();

    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    assertThatThrownBy(() -> driver.acquire(shell(slot2, spec2)))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, times(1)).execute("DROP SCHEMA IF EXISTS \"kg_bbbbcccc_it_y\" CASCADE");
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  @Test
  void acquire_derivedGroup_ddlFails_noRollbackAction_logsDebugOnly() throws SQLException {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    stubExecuteCallbackFailure("42P06");
    Slot slot = newSlot(SLOT_ID, "placeholder");

    Logger logger = (Logger) LoggerFactory.getLogger(PostgresSlotDriver.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    try {
      assertThatThrownBy(
              () ->
                  local.acquire(
                      shell(slot, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null))))
          .isInstanceOf(SystemException.class);
      assertThat(logEvents.list)
          .anySatisfy(
              event -> {
                assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                assertThat(event.getFormattedMessage())
                    .contains("nothing to roll back")
                    .contains("ku_" + DERIVED_HEX);
              });
      assertThat(
              logEvents.list.stream()
                  .filter(event -> event.getLevel() == Level.ERROR)
                  .map(ILoggingEvent::getFormattedMessage)
                  .filter(message -> message.contains("acquire failed, rolling back"))
                  .toList())
          .isEmpty();
    } finally {
      logger.setLevel(originalLevel);
    }
    verifyNoInteractions(membership);
    verify(jdbc, never()).execute(anyString());
  }

  @Test
  void acquire_reusedGroup_ddlFails_leavesMemberWithoutDroppingResources() throws SQLException {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(group);
    stubExecuteCallbackFailure("42P06");
    String slot2 = "slot-bbbbccccddddeeeeffff00001111aaaabbbb";

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(slot2, "placeholder"), spec2)))
        .isInstanceOf(SystemException.class);

    assertThat(groupMembership.events()).contains("leave:1:" + slot2 + ":true:false");
    assertThat(groupMembership.hasGroup(1L)).isTrue();
    verify(jdbc, never()).execute(anyString());
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  private void stubExecuteCallbackToRun(
      boolean failExecute, boolean failRollback, boolean failRestore, boolean grantGranted)
      throws SQLException {
    stubExecuteCallbackToRun(
        failingConnection(failExecute, failRollback, failRestore, grantGranted));
  }

  private void stubExecuteCallbackToRun(Connection connection) throws SQLException {
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            inv -> {
              try {
                return ((ConnectionCallback<?>) inv.getArgument(0, ConnectionCallback.class))
                    .doInConnection(connection);
              } catch (SQLException e) {

                throw new UncategorizedSQLException("execute", "batch-ddl", e);
              }
            });
  }

  private void stubExecuteCallbackFailure(String sqlState) throws SQLException {
    Connection connection = mock(Connection.class);
    Statement statement = mock(Statement.class);
    when(connection.createStatement()).thenReturn(statement);
    when(statement.execute(anyString())).thenThrow(new SQLException("batch ddl failed", sqlState));
    stubExecuteCallbackToRun(connection);
  }

  private void stubExecuteCallbackCommitFailure() throws SQLException {
    Connection connection = failingConnection(false, false, false, true);
    AtomicInteger commits = new AtomicInteger();
    doAnswer(
            invocation -> {
              if (commits.incrementAndGet() == 1) {
                throw new SQLException("commit failed");
              }
              return null;
            })
        .when(connection)
        .commit();
    stubExecuteCallbackToRun(connection);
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
  void acquire_ddlSucceeded_timerFailureRollsBack() throws SQLException {
    stubExecuteCallbackToRun(false, false, false, true);
    PhaseRecordFailureTimerRegistry registry = new PhaseRecordFailureTimerRegistry();
    registry.failOnRecord("schema", 2, new IllegalStateException("schema timer failed"));
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog, membership, properties, new InMemorySnapshotStore(), handle -> jdbc, registry);
    RuntimeException timerFailure = registry.failure;

    assertThatThrownBy(
            () ->
                local.acquire(
                    shell(
                        newSlot(SLOT_ID, "placeholder"),
                        new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null))))
        .isSameAs(timerFailure);

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    verify(jdbc, times(1)).execute(any(ConnectionCallback.class));
    verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    verify(jdbc).execute("DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
    verifyNoInteractions(membership);
  }

  @Test
  void acquire_joinGroupSucceeded_timerFailureLeavesNewGroup() {
    PhaseRecordFailureTimerRegistry registry = new PhaseRecordFailureTimerRegistry();
    registry.failOnRecord("credentials", 1, new IllegalStateException("join timer failed"));
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "u1", "p1"));
    when(membership.leave(1L, SLOT_ID, false))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog, membership, properties, new InMemorySnapshotStore(), handle -> jdbc, registry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isSameAs(registry.failure);

    verify(membership).leave(1L, SLOT_ID, false);
    verify(jdbc, never()).execute(any(ConnectionCallback.class));
  }

  @Test
  void acquire_actionAndTimerBothFail_actionExceptionPreservedWithSuppressedTimer()
      throws SQLException {
    stubExecuteCallbackToRun(false, false, false, true);
    PhaseRecordFailureTimerRegistry registry = new PhaseRecordFailureTimerRegistry();
    registry.failOnRecord("credentials", 2, new IllegalStateException("confirm timer failed"));
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "u1", "p1"));
    SystemException confirmFailure =
        new SystemException(SystemErrorCode.ILLEGAL_STATE, "confirm failed");
    doThrow(confirmFailure).when(membership).confirm(1L, SLOT_ID, "p1", null);
    when(membership.leave(1L, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog, membership, properties, new InMemorySnapshotStore(), handle -> jdbc, registry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isSameAs(confirmFailure)
        .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(registry.failure));
    verify(jdbc).execute("DROP SCHEMA IF EXISTS \"kg_" + DERIVED_HEX + "_it_x\" CASCADE");
    verify(jdbc).execute("DROP ROLE IF EXISTS \"u1\"");
  }

  @Test
  void acquire_timerFailureAfterConfirm_reusedGroupLeavesWithoutDroppingRole() throws SQLException {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    CredentialsSuccessTimerRegistry registry = new CredentialsSuccessTimerRegistry();
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            groupMembership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            registry);
    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(group);
    RuntimeException timerFailure = new IllegalStateException("timer registration failed");
    registry.failCredentialsSuccess(timerFailure);
    stubExecuteCallbackToRun(false, false, false, true);
    String slot2 = "slot-bbbbccccddddeeeeffff00001111aaaabbbb";

    assertThatThrownBy(() -> local.acquire(shell(newSlot(slot2, "placeholder"), spec2)))
        .isSameAs(timerFailure);

    assertThat(groupMembership.events()).contains("leave:1:" + slot2 + ":true:false");
    assertThat(groupMembership.hasGroup(1L)).isTrue();
    verify(jdbc).execute("DROP SCHEMA IF EXISTS \"kg_bbbbcccc_it_y\" CASCADE");
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
  }

  @Test
  void acquire_timerFailureAfterConfirm_reusedGroupAtZeroDropsRole() throws SQLException {
    stubExecuteCallbackToRun(false, false, false, true);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.REUSE, "u1", "p1"));
    when(membership.leave(1L, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    CredentialsSuccessTimerRegistry registry = new CredentialsSuccessTimerRegistry();
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog, membership, properties, new InMemorySnapshotStore(), handle -> jdbc, registry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    RuntimeException timerFailure = new IllegalStateException("timer registration failed");
    registry.failCredentialsSuccess(timerFailure);

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isSameAs(timerFailure);

    verify(membership).leave(1L, SLOT_ID, true);
    verify(jdbc).execute("DROP SCHEMA IF EXISTS \"kg_" + DERIVED_HEX + "_it_x\" CASCADE");
    verify(jdbc).execute("DROP ROLE IF EXISTS \"u1\"");
  }

  @Test
  void acquire_leaveFailureAfterConfirm_isSuppressedOnOriginalTimerFailure() throws SQLException {
    stubExecuteCallbackToRun(false, false, false, true);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.REUSE, "u1", "p1"));
    SystemException leaveFailure =
        new SystemException(SystemErrorCode.ILLEGAL_STATE, "leave failed");
    doThrow(leaveFailure).when(membership).leave(1L, SLOT_ID, true);
    CredentialsSuccessTimerRegistry registry = new CredentialsSuccessTimerRegistry();
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog, membership, properties, new InMemorySnapshotStore(), handle -> jdbc, registry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    RuntimeException timerFailure = new IllegalStateException("timer registration failed");
    registry.failCredentialsSuccess(timerFailure);

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isSameAs(timerFailure)
        .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(leaveFailure));
  }

  @Test
  void acquire_leaveFailureAfterConfirmFailure_isSuppressed() throws SQLException {
    stubExecuteCallbackToRun(false, false, false, true);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "u1", "p1"));
    SystemException confirmFailure =
        new SystemException(SystemErrorCode.ILLEGAL_STATE, "confirm failed");
    doThrow(confirmFailure).when(membership).confirm(1L, SLOT_ID, "p1", null);
    SystemException leaveFailure =
        new SystemException(SystemErrorCode.ILLEGAL_STATE, "leave failed");
    doThrow(leaveFailure).when(membership).leave(1L, SLOT_ID, true);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isSameAs(confirmFailure)
        .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(leaveFailure));
  }

  @Test
  void acquire_rollbackFailureSameAsOriginal_doesNotSuppressItself() throws SQLException {
    DataAccessException originalFailure = new DataAccessException("original failure") {};
    Connection connection = failingConnection(false, false, false, false);

    when(connection.prepareStatement(contains("has_database_privilege")))
        .thenThrow(originalFailure);
    stubExecuteCallbackToRun(connection);
    doThrow(originalFailure).when(jdbc).execute(anyString());

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(
                        newSlot(SLOT_ID, "placeholder"),
                        new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.TRUE))))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> {
              assertThat(e.getCause()).isSameAs(originalFailure);
              assertThat(e.getCause().getSuppressed()).isEmpty();
            });
    verify(jdbc, times(2)).execute(anyString());
  }

  @Test
  void acquire_ddlFailureMidBatch_rollsBackWithoutDroppingUncreatedResources() throws SQLException {
    stubExecuteCallbackToRun(true, false, false, true);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                local.acquire(shell(slot, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null))))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    verify(jdbc, times(1)).execute(any(ConnectionCallback.class));
    verify(jdbc, never()).execute(anyString());
    verifyNoInteractions(membership);
  }

  @Test
  void acquire_allSchemaCandidatesCollide_doesNotDropUncreatedResources() throws SQLException {
    stubExecuteCallbackFailure("42P06");
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);

    assertThatThrownBy(
            () ->
                local.acquire(
                    shell(
                        newSlot(SLOT_ID, "placeholder"),
                        new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null))))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("all 4 candidate windows");

    verify(jdbc, times(4)).execute(any(ConnectionCallback.class));
    verify(jdbc, never()).execute(anyString());
    verifyNoInteractions(membership);
  }

  @Test
  void acquire_createRoleCollision_doesNotDropExistingRole() throws SQLException {
    stubExecuteCallbackFailure("42710");
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "u1", "p1"));
    when(membership.leave(1L, SLOT_ID, false))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.PROVISION_FAILED));

    verify(jdbc, times(1)).execute(any(ConnectionCallback.class));
    verify(jdbc, never()).execute(anyString());
    verify(membership).leave(1L, SLOT_ID, false);
  }

  @Test
  void acquire_everyCleanupFailureStillWrapsProvisionFailed() throws SQLException {

    stubExecuteCallbackToRun(false, true, true, false);

    DataAccessException schemaCleanupFailure = new DataAccessException("schema cleanup boom") {};
    DataAccessException roleCleanupFailure = new DataAccessException("role cleanup boom") {};
    doThrow(schemaCleanupFailure).when(jdbc).execute(startsWith("DROP SCHEMA"));
    doThrow(roleCleanupFailure).when(jdbc).execute(startsWith("DROP ROLE"));
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(slot, new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.TRUE))))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.PROVISION_FAILED);
              assertThat(e.getCause().getSuppressed())
                  .containsExactly(schemaCleanupFailure, roleCleanupFailure);
            });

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
    verify(jdbc, times(1)).execute(startsWith("DROP SCHEMA IF EXISTS"));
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
    String role = "ku_" + DERIVED_HEX;
    String schema = "kg_" + DERIVED_HEX + "_it_x";
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            schema,
            null,
            null,
            new SlotCredentials(role, "slot-pass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    stubSpecificRoleExists(role);
    when(jdbc.queryForList(
            eq("SELECT 1 FROM pg_namespace WHERE nspname = ?"), eq(String.class), eq(schema)))
        .thenReturn(List.of("1"));
    when(jdbc.queryForList(contains("pg_database"), eq(String.class), eq(role)))
        .thenReturn(List.of("x"));
    String databaseWithQuote = "kailash\"db";
    when(jdbc.queryForObject("SELECT current_database()", String.class))
        .thenReturn(databaseWithQuote);

    Connection revokeConnection = mock(Connection.class);
    Statement revokeStatement = mock(Statement.class);
    when(revokeConnection.createStatement()).thenReturn(revokeStatement);
    List<String> revokeSql = new java.util.ArrayList<>();
    when(revokeStatement.execute(anyString()))
        .thenAnswer(
            invocation -> {
              revokeSql.add(invocation.getArgument(0));
              return false;
            });

    Connection dropConnection = mock(Connection.class);
    Statement dropStatement = mock(Statement.class);
    when(dropConnection.createStatement()).thenReturn(dropStatement);
    List<String> dropSql = new java.util.ArrayList<>();
    when(dropStatement.execute(anyString()))
        .thenAnswer(
            invocation -> {
              String sql = invocation.getArgument(0);
              dropSql.add(sql);
              if (sql.startsWith("GRANT ")) {
                throw new SQLException("drop role transaction failed");
              }
              return false;
            });

    AtomicInteger callbackCount = new AtomicInteger();
    when(jdbc.execute(any(ConnectionCallback.class)))
        .thenAnswer(
            invocation -> {
              ConnectionCallback<?> callback = invocation.getArgument(0);
              Connection connection =
                  callbackCount.incrementAndGet() == 1 ? revokeConnection : dropConnection;
              try {
                return callback.doInConnection(connection);
              } catch (SQLException e) {
                throw new UncategorizedSQLException("execute", "deprovision", e);
              }
            });

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(DataAccessException.class);

    assertThat(revokeSql)
        .containsExactly(
            "ALTER ROLE \"" + role + "\" NOLOGIN",
            "REVOKE ALL PRIVILEGES ON SCHEMA \"" + schema + "\" FROM \"" + role + "\"");
    assertThat(dropSql)
        .containsExactly(
            "SET LOCAL lock_timeout = '5s'",
            "REVOKE ALL PRIVILEGES ON DATABASE \"kailash\"\"db\" FROM \"" + role + "\"",
            "GRANT \"" + role + "\" TO CURRENT_USER WITH SET TRUE, INHERIT FALSE");
    verify(revokeConnection).commit();
    verify(dropConnection).rollback();
    verify(dropConnection).setAutoCommit(true);
  }

  @Test
  void deprovision_revokeCommitsBeforeBackendLookup() throws SQLException {
    String role = "ku_" + DERIVED_HEX;
    String schema = "kg_" + DERIVED_HEX + "_it_x";
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            schema,
            null,
            null,
            new SlotCredentials(role, "slot-pass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    stubSpecificRoleExists(role);
    when(jdbc.queryForList(
            eq("SELECT 1 FROM pg_namespace WHERE nspname = ?"), eq(String.class), eq(schema)))
        .thenReturn(List.of("1"));
    Connection connection = mock(Connection.class);
    Statement statement = mock(Statement.class);
    when(connection.createStatement()).thenReturn(statement);
    stubExecuteCallbackToRun(connection);

    driver.deprovision(shell(slot));

    InOrder ordered = inOrder(connection, statement, jdbc);
    ordered.verify(statement).execute("ALTER ROLE \"" + role + "\" NOLOGIN");
    ordered
        .verify(statement)
        .execute("REVOKE ALL PRIVILEGES ON SCHEMA \"" + schema + "\" FROM \"" + role + "\"");
    ordered.verify(connection).commit();
    ordered
        .verify(jdbc)
        .queryForList("SELECT pid FROM pg_stat_activity WHERE usename = ?", Long.class, role);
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
            new InMemoryCredentialGroupMembership(),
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

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    when(jdbc.queryForList(
            eq("SELECT 1 FROM pg_namespace WHERE nspname = ?"), eq(String.class), eq(schema)))
        .thenReturn(List.of("1"));
    org.mockito.Mockito.clearInvocations(jdbc);
    driver.deprovision(shell(provisioned));

    InOrder ordered = inOrder(jdbc);
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> revokeCb =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(revokeCb.capture());
    assertThat(runConnectionCallback(revokeCb.getValue()))
        .containsExactly(
            "ALTER ROLE \"ku_" + DERIVED_HEX + "\" NOLOGIN",
            "REVOKE ALL PRIVILEGES ON SCHEMA \"" + schema + "\" FROM \"ku_" + DERIVED_HEX + "\"");
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

    org.mockito.ArgumentCaptor<ConnectionCallback<?>> cb =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(cb.capture());
    assertThat(runConnectionCallback(cb.getValue()))
        .containsExactly(
            "SET LOCAL lock_timeout = '5s'",
            "GRANT \"ku_" + DERIVED_HEX + "\" TO CURRENT_USER WITH SET TRUE, INHERIT FALSE",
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
    verify(jdbc, org.mockito.Mockito.times(4)).execute(cb.capture());
    assertThat(runConnectionCallback(cb.getValue()))
        .containsExactly(
            "SET LOCAL lock_timeout = '5s'",
            "GRANT \"u1\" TO CURRENT_USER WITH SET TRUE, INHERIT FALSE",
            "SET ROLE \"u1\"",
            "DROP OWNED BY \"u1\" CASCADE",
            "RESET ROLE",
            "DROP ROLE IF EXISTS \"u1\"");
  }

  @Test
  void deprovision_dropSchemaFailure_afterLeaveDoesNotRestoreMembership() {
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
    assertThat(phaseTimer("deprovision", "credentials", "success").count()).isEqualTo(1);
    assertThat(findPhaseTimer("deprovision", "credentials", "failure")).isNull();

    doNothing().when(jdbc).execute(startsWith("DROP SCHEMA"));
    driver.deprovision(shell(provisioned));
    verify(jdbc).execute("DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
  }

  @Test
  void deprovision_leaveSucceeded_timerFailureIsNonFatal() {
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    AcquireResult out = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec));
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
    PhaseRecordFailureTimerRegistry registry = new PhaseRecordFailureTimerRegistry();
    registry.failOnRecord(
        "deprovision", "credentials", 1, new IllegalStateException("leave timer failed"));
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            groupMembership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            registry);

    assertThatCode(() -> local.deprovision(shell(provisioned))).doesNotThrowAnyException();

    assertThat(groupMembership.events()).contains("leave:1:" + SLOT_ID + ":true:true");
    assertThat(groupMembership.hasGroup(1L)).isFalse();
    verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + out.resourceName() + "\" CASCADE");
    verify(jdbc).execute("DROP ROLE IF EXISTS \"u1\"");
    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.ERROR);
              assertThat(event.getFormattedMessage())
                  .contains("phase timer failed after successful action");
              assertThat(event.getThrowableProxy()).isNotNull();
              assertThat(event.getThrowableProxy().getMessage()).contains("leave timer failed");
            });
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
  void deprovision_afterProcessRestart_groupRowMissing_dropsRoleIdempotently() {

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    SlotCredentials persisted = new SlotCredentials("group-user", "somepass", null);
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
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> revokeCb =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(revokeCb.capture());
    assertThat(runConnectionCallback(revokeCb.getValue()))
        .containsExactly("ALTER ROLE \"group-user\" NOLOGIN");
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> cb2 =
        org.mockito.ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(cb2.capture());
    assertThat(runConnectionCallback(cb2.getValue()))
        .containsExactly(
            "SET LOCAL lock_timeout = '5s'",
            "GRANT \"group-user\" TO CURRENT_USER WITH SET TRUE, INHERIT FALSE",
            "SET ROLE \"group-user\"",
            "DROP OWNED BY \"group-user\" CASCADE",
            "RESET ROLE",
            "DROP ROLE IF EXISTS \"group-user\"");
  }

  @Test
  void deprovision_groupMissingRecovery_dropRoleFails_throwsDeprovisionFailed() {
    doReturn(null)
        .doThrow(new DataAccessException("revoke boom") {})
        .when(jdbc)
        .execute(any(ConnectionCallback.class));
    stubSpecificRoleExists("group-user");
    Slot slot =
        new Slot(
            SLOT_ID,
            "postgresql",
            "kg_" + DERIVED_HEX + "_it_x",
            null,
            null,
            new SlotCredentials("group-user", "somepass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);
    verify(jdbc).execute("DROP SCHEMA IF EXISTS \"kg_" + DERIVED_HEX + "_it_x\" CASCADE");
  }

  @Test
  void deprovision_missingCredentials_throwsSystemException() {
    Slot slot = newSlot(SLOT_ID, "kg_" + DERIVED_HEX + "_it_x");

    assertThatThrownBy(() -> driver.deprovision(shell(slot))).isInstanceOf(SystemException.class);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void deprovision_pendingResourceName_isNoOpBeforeValidationAndCredentialLookup() {
    String resourceName = PgSlotSpec.pendingResourceName(SLOT_ID);
    assertThat(new PgSlotSpec("suffix", null).resourceName(SLOT_ID)).isEqualTo(resourceName);
    Slot slot = newSlot(SLOT_ID, resourceName);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);

    assertThatCode(() -> local.deprovision(shell(slot))).doesNotThrowAnyException();

    verifyNoInteractions(jdbc, catalog, membership);
    assertThat(logEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("outcome=SUCCESS")
                  .contains(SLOT_ID)
                  .contains(resourceName);
            });
  }

  @Test
  void deprovision_pendingResourceName_sharedGroupLeavesMembershipWithoutJdbc() {
    String resourceName = PgSlotSpec.pendingResourceName(SLOT_ID);
    Slot slot = newSlot(SLOT_ID, resourceName);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.leave(1L, SLOT_ID, false))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog, membership, properties, new InMemorySnapshotStore(), h -> jdbc, meterRegistry);

    assertThatCode(() -> local.deprovision(shellWithGroup(slot, 1L))).doesNotThrowAnyException();

    verify(membership).leave(1L, SLOT_ID, false);
    verifyNoInteractions(jdbc, catalog);
  }

  @Test
  void deprovision_pendingResourceNameMustExactlyMatchRequestSlotId() {
    for (String resourceName :
        new String[] {
          "pg-pending-slot-bbbbccccddddeeeeffff00001111aaaabbbb",
          "pg-pending-" + SLOT_ID + "-extra",
          "pg-pending-x" + SLOT_ID,
          "xpg-pending-" + SLOT_ID
        }) {
      Slot slot =
          new Slot(
              SLOT_ID,
              "postgresql",
              resourceName,
              null,
              null,
              null,
              SlotStatus.PROVISIONING,
              null,
              null,
              null,
              null,
              INSTANCE);
      assertThatThrownBy(() -> driver.deprovision(shell(slot)))
          .as("resourceName=%s", resourceName)
          .isInstanceOf(BadRequestException.class);
    }
    for (String slotId : new String[] {null, "", "slot-bbbbccccddddeeeeffff00001111aaaabbbb"}) {
      Slot slot =
          new Slot(
              slotId,
              "postgresql",
              "pg-pending-" + SLOT_ID,
              null,
              null,
              null,
              SlotStatus.PROVISIONING,
              null,
              null,
              null,
              null,
              INSTANCE);
      assertThrows(
          BadRequestException.class, () -> driver.deprovision(shell(slot)), "slotId=" + slotId);
    }

    Slot emptySlotId =
        new Slot(
            "",
            "postgresql",
            "pg-pending-",
            null,
            null,
            null,
            SlotStatus.PROVISIONING,
            null,
            null,
            null,
            null,
            INSTANCE);
    assertThrows(BadRequestException.class, () -> driver.deprovision(shell(emptySlotId)));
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
    Slot slot =
        new Slot(
            "s-snap",
            "postgresql",
            "tenant_snap",
            null,
            null,
            new SlotCredentials("u1", "p1", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    DataSource dataSource = mock(DataSource.class);
    Connection connection = mock(Connection.class);
    PGConnection pgConnection = mock(PGConnection.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.createStatement()).thenReturn(mock(Statement.class));
    when(connection.unwrap(PGConnection.class)).thenReturn(pgConnection);
    when(pgConnection.getCopyAPI()).thenReturn(mock(CopyManager.class));

    when(jdbc.queryForObject("SELECT current_setting('server_version_num')::int", Integer.class))
        .thenReturn(180004);
    PostgresSlotDriver dumpStubDriver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected");
            },
            (instance, schema, serverMajor, slotRole) -> "-- stub pg_dump output for " + schema,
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
  void acquire_requestedCredentialsUsernameTooLong_rejectedBeforeGroupCreation() {
    String tooLongUsername = "u".repeat(64);
    SlotCredentials group = new SlotCredentials(tooLongUsername, "p1", null);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(group);
    Slot slot = newSlot(SLOT_ID, "placeholder");
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);

    assertThatThrownBy(() -> local.acquire(shellWithGroup(slot, spec, INSTANCE_HANDLE)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("role name too long");

    verifyNoInteractions(membership);
    verify(jdbc, never()).execute(any(ConnectionCallback.class));
  }

  @Test
  void acquire_requestedCredentialsUsername63Utf8Bytes_isAccepted() {
    String username = "é".repeat(31) + "a";
    assertThat(username.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(63);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials(username, "p1", null));

    AcquireResult out = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec));

    assertThat(out.credentials().username()).isEqualTo(username);
    assertThat(runCapturedAcquireCallbacks().get(0)).contains("CREATE ROLE \"" + username + "\"");
  }

  @Test
  void acquire_requestedCredentialsUsername64Utf8Bytes_rejectedBeforeGroupCreation() {
    String username = "é".repeat(32);
    assertThat(username.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(64);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials(username, "p1", null));
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("63 UTF-8 bytes")
        .hasMessageContaining("utf8Length=64");

    verifyNoInteractions(membership);
    verify(jdbc, never()).execute(any(ConnectionCallback.class));
  }

  @Test
  void acquire_roleAccountExistsFailure_leavesNewGroupAndPreservesOriginal() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(1L, SLOT_ID, "p1"))
        .thenReturn(joinResult(CredentialGroupJoinDecision.CREATE, "u1", "p1"));
    when(membership.leave(1L, SLOT_ID, false))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    PostgresSlotDriver local =
        new PostgresSlotDriver(
            catalog,
            membership,
            properties,
            new InMemorySnapshotStore(),
            handle -> jdbc,
            meterRegistry);
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    DataAccessException probeFailure = new DataAccessException("role probe failed") {};
    when(jdbc.queryForList(
            eq("SELECT rolname FROM pg_roles WHERE rolname = ?"), eq(String.class), eq("u1")))
        .thenThrow(probeFailure);

    assertThatThrownBy(
            () ->
                local.acquire(
                    shellWithGroup(newSlot(SLOT_ID, "placeholder"), spec, INSTANCE_HANDLE)))
        .isSameAs(probeFailure);

    verify(membership).leave(1L, SLOT_ID, false);
    verify(jdbc, never()).execute(any(ConnectionCallback.class));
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
            new InMemoryCredentialGroupMembership(),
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
            new InMemoryCredentialGroupMembership(),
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

  private ShellRequest shell(Slot slot, PgSlotSpec spec) {
    return shell(slot, spec, INSTANCE_HANDLE);
  }

  private ShellRequest shell(Slot slot, PgSlotSpec spec, InstanceHandle instance) {
    SlotCredentials requested = spec.requestedCredentials();
    if (requested != null) {
      groupMembership.defineGroup(1L, requested.username(), requested.password(), null);
    }
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        PgSpecTranslator.toShellSpec(spec),
        instance,
        null,
        null,
        spec.requestedCredentials() == null ? null : 1L);
  }

  private ShellRequest shellWithGroup(Slot slot, PgSlotSpec spec, InstanceHandle instance) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        PgSpecTranslator.toShellSpec(spec),
        instance,
        null,
        null,
        1L);
  }

  private ShellRequest shellWithGroup(Slot slot, long credentialGroupId) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE,
        null,
        null,
        credentialGroupId);
  }

  private static CredentialGroupJoinResult joinResult(
      CredentialGroupJoinDecision decision, String username, String password) {
    return new CredentialGroupJoinResult(decision, username, password, null, List.of());
  }

  private ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE,
        null,
        null,
        slot.credentials() != null && !slot.credentials().username().startsWith("ku_") ? 1L : null);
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

  private static final class PhaseRecordFailureTimerRegistry extends SimpleMeterRegistry {
    private String operation = "acquire";
    private String phase;
    private int failOnRecord;
    private int records;
    private RuntimeException failure;

    private void failOnRecord(String phase, int failOnRecord, RuntimeException failure) {
      failOnRecord("acquire", phase, failOnRecord, failure);
    }

    private void failOnRecord(
        String operation, String phase, int failOnRecord, RuntimeException failure) {
      this.operation = operation;
      this.phase = phase;
      this.failOnRecord = failOnRecord;
      this.failure = failure;
    }

    @Override
    protected Timer newTimer(
        Meter.Id id,
        DistributionStatisticConfig distributionStatisticConfig,
        PauseDetector pauseDetector) {
      if (phase == null
          || !("kailash.postgresql.driver".equals(id.getName())
              && operation.equals(id.getTag("operation"))
              && phase.equals(id.getTag("phase")))) {
        return super.newTimer(id, distributionStatisticConfig, pauseDetector);
      }
      return new CumulativeTimer(
          id, Clock.SYSTEM, distributionStatisticConfig, pauseDetector, getBaseTimeUnit()) {
        @Override
        protected void recordNonNegative(long amount, TimeUnit unit) {
          if (++records == failOnRecord) {
            throw failure;
          }
          super.recordNonNegative(amount, unit);
        }
      };
    }
  }

  private static final class CredentialsSuccessTimerRegistry extends SimpleMeterRegistry {
    private int credentialsSuccessRegistrations;
    private RuntimeException failure;

    private void failCredentialsSuccess(RuntimeException failure) {
      this.failure = failure;
      this.credentialsSuccessRegistrations = 0;
      Timer existing =
          find("kailash.postgresql.driver")
              .tags("operation", "acquire", "phase", "credentials", "outcome", "success")
              .timer();
      if (existing != null) {
        remove(existing);
      }
    }

    @Override
    protected Timer newTimer(
        Meter.Id id,
        DistributionStatisticConfig distributionStatisticConfig,
        PauseDetector pauseDetector) {
      boolean credentialsSuccess =
          "kailash.postgresql.driver".equals(id.getName())
              && "acquire".equals(id.getTag("operation"))
              && "credentials".equals(id.getTag("phase"))
              && "success".equals(id.getTag("outcome"));
      if (credentialsSuccess && failure != null && ++credentialsSuccessRegistrations == 2) {
        throw failure;
      }
      if (credentialsSuccess && failure != null && credentialsSuccessRegistrations == 1) {
        return new CumulativeTimer(
            id, Clock.SYSTEM, distributionStatisticConfig, pauseDetector, getBaseTimeUnit()) {
          @Override
          protected void recordNonNegative(long amount, TimeUnit unit) {
            super.recordNonNegative(amount, unit);
            remove(this);
          }
        };
      }
      return super.newTimer(id, distributionStatisticConfig, pauseDetector);
    }
  }
}
