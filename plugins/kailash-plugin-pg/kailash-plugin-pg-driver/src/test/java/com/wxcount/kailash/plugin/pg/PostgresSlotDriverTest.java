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
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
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
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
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

  private void stubGrantVerification() {
    when(jdbc.queryForObject(contains("has_database_privilege"), eq(Boolean.class), anyString()))
        .thenReturn(Boolean.TRUE);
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

    verify(jdbc, never()).execute(startsWith("CREATE ROLE"));

    AcquireResult retry = driver.acquire(shell(slot, spec));
    verify(jdbc).execute(startsWith("CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'"));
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

    PgSlotSpec retry = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    retry.setRequestedCredentials(group);
    AcquireResult out = driver.acquire(shell(slot, retry));
    verify(jdbc).execute("CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'");
    assertThat(out.credentials().username()).isEqualTo("u1");
  }

  @Test
  void acquire_success_executesDdlSequenceInOrder() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    AcquireResult out = driver.acquire(shell(slot, spec));

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    String role = "ku_" + DERIVED_HEX;
    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    ordered.verify(jdbc).execute("CREATE SCHEMA \"" + schema + "\"");

    ordered.verify(jdbc).execute("CREATE EXTENSION IF NOT EXISTS \"ltree\" WITH SCHEMA public");
    ordered.verify(jdbc).execute("CREATE EXTENSION IF NOT EXISTS \"pg_trgm\" WITH SCHEMA public");
    ordered.verify(jdbc).execute(startsWith("CREATE ROLE \"" + role + "\" LOGIN PASSWORD E'"));
    ordered
        .verify(jdbc)
        .execute("GRANT USAGE, CREATE ON SCHEMA \"" + schema + "\" TO \"" + role + "\"");
    ordered
        .verify(jdbc)
        .execute(
            "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                + schema
                + "\" GRANT ALL ON TABLES TO \""
                + role
                + "\"");
    ordered
        .verify(jdbc)
        .execute(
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

    verify(jdbc, never()).execute(startsWith("GRANT CREATE ON DATABASE"));
    assertThat(phaseTimer("acquire", "schema", "success").count()).isEqualTo(2);
    assertThat(phaseTimer("acquire", "credentials", "success").count()).isEqualTo(3);
    assertThat(phaseTimer("acquire", "extensions", "success").count()).isEqualTo(1);
    assertThat(phaseTimer("acquire", "privileges", "success").count()).isEqualTo(1);
    assertThat(findPhaseTimer("acquire", "pool", "success")).isNull();

    assertSmallElapsedMillis("acquire", "schema", "success");
    assertSmallElapsedMillis("acquire", "credentials", "success");
    assertSmallElapsedMillis("acquire", "extensions", "success");
    assertSmallElapsedMillis("acquire", "privileges", "success");
    assertThat(meterRegistry.getMeters())
        .allSatisfy(
            meter ->
                assertThat(meter.getId().getTags())
                    .extracting(Tag::getKey)
                    .containsExactlyInAnyOrder("operation", "phase", "outcome"));
  }

  @Test
  void acquire_createSchemaPrivilegeTrue_grantsCreateOnDatabase() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.TRUE);
    stubGrantVerification();

    driver.acquire(shell(slot, spec));

    String role = "ku_" + DERIVED_HEX;
    InOrder ordered = inOrder(jdbc);
    ordered
        .verify(jdbc)
        .execute(
            "GRANT USAGE, CREATE ON SCHEMA \"kg_" + DERIVED_HEX + "_it_x\" TO \"" + role + "\"");
    ordered
        .verify(jdbc)
        .execute("GRANT CREATE ON DATABASE \"" + DATABASE + "\" TO \"" + role + "\"");
  }

  @Test
  void acquire_createSchemaPrivilegeFalse_noCreateOnDatabase() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), Boolean.FALSE);

    driver.acquire(shell(slot, spec));

    verify(jdbc, never()).execute(startsWith("GRANT CREATE ON DATABASE"));
  }

  @Test
  void acquire_existingGroup_secondSlotRequestsCreateSchemaPrivilege_alsoGrants() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    verify(jdbc, never()).execute(startsWith("GRANT CREATE ON DATABASE"));

    stubGrantVerification();
    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), Boolean.TRUE);
    spec2.setRequestedCredentials(group);
    driver.acquire(
        shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    verify(jdbc, times(1)).execute("GRANT CREATE ON DATABASE \"" + DATABASE + "\" TO \"u1\"");
  }

  @Test
  void acquire_customExtensions_onlyConfiguredExtensionPreinstalled() {
    properties.setExtensions(List.of("custom_ext"));
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    driver.acquire(shell(slot, spec));

    verify(jdbc).execute("CREATE EXTENSION IF NOT EXISTS \"custom_ext\" WITH SCHEMA public");
    verify(jdbc, never()).execute(startsWith("CREATE EXTENSION IF NOT EXISTS \"ltree\""));
    verify(jdbc, never()).execute(startsWith("CREATE EXTENSION IF NOT EXISTS \"pg_trgm\""));
  }

  @Test
  void acquire_extensionFailure_recordsOnlyEnteredPhaseOutcomes() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    doThrow(new DataAccessException("extension unavailable") {})
        .when(jdbc)
        .execute(startsWith("CREATE EXTENSION"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    assertThat(phaseTimer("acquire", "schema", "success").count()).isEqualTo(2);
    assertThat(phaseTimer("acquire", "credentials", "success").count()).isEqualTo(1);
    assertThat(phaseTimer("acquire", "extensions", "failure").count()).isEqualTo(1);
    assertThat(findPhaseTimer("acquire", "privileges", "success")).isNull();
    assertThat(findPhaseTimer("acquire", "privileges", "failure")).isNull();
  }

  @Test
  void acquire_emptyExtensions_noCreateExtensionDdl() {
    properties.setExtensions(List.of());
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    driver.acquire(shell(slot, spec));

    verify(jdbc, never()).execute(startsWith("CREATE EXTENSION"));
  }

  @Test
  void acquire_invalidExtensionName_throwsBadRequest_noDdlReachedPg() {
    properties.setExtensions(List.of("LTREE"));
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid extension name");

    verify(jdbc, never()).execute(startsWith("CREATE EXTENSION"));
  }

  @Test
  void acquire_extensionNameWithInjection_throwsBadRequest() {
    properties.setExtensions(List.of("ltree\"; DROP ROLE"));
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);
    verify(jdbc, never()).execute(startsWith("CREATE EXTENSION"));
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

    verify(jdbc, times(1)).execute("CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'");

    verify(jdbc).execute("GRANT USAGE, CREATE ON SCHEMA \"" + out2.resourceName() + "\" TO \"u1\"");
    assertThat(out2.credentials().username()).isEqualTo("u1");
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
    ArgumentCaptor<String> ddl = ArgumentCaptor.forClass(String.class);
    verify(jdbc, times(9)).execute(ddl.capture());
    assertThat(ddl.getAllValues())
        .containsExactly(
            "DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE",
            "CREATE SCHEMA \"" + schema + "\"",
            "CREATE EXTENSION IF NOT EXISTS \"ltree\" WITH SCHEMA public",
            "CREATE EXTENSION IF NOT EXISTS \"pg_trgm\" WITH SCHEMA public",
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
    doThrow(new DataAccessException("boom") {}).when(jdbc).execute(startsWith("GRANT"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    String schema = "kg_" + DERIVED_HEX + "_it_x";
    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute(startsWith("GRANT"));
    ordered.verify(jdbc).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    ordered.verify(jdbc).execute("DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
  }

  @Test
  void acquire_grantFailure_existingGroup_rollsBackSchemaOnly() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    PgSlotSpec spec1 = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    PgSlotSpec spec2 = new PgSlotSpec("it_y", new PgSeedSpec(List.of()), null);
    spec2.setRequestedCredentials(group);
    doThrow(new DataAccessException("boom") {}).when(jdbc).execute(startsWith("GRANT"));

    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    assertThatThrownBy(() -> driver.acquire(shell(slot2, spec2)))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, times(2)).execute("DROP SCHEMA IF EXISTS \"kg_bbbbcccc_it_y\" CASCADE");
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));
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

    ordered
        .verify(jdbc)
        .execute(
            "REVOKE ALL PRIVILEGES ON DATABASE \""
                + DATABASE
                + "\" FROM \"ku_"
                + DERIVED_HEX
                + "\"");
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> cb =
        ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(cb.capture());

    assertThat(runConnectionCallback(cb.getValue()))
        .containsExactly(
            "GRANT \"ku_" + DERIVED_HEX + "\" TO CURRENT_USER WITH SET TRUE",
            "SET ROLE \"ku_" + DERIVED_HEX + "\"",
            "DROP OWNED BY \"ku_" + DERIVED_HEX + "\" CASCADE",
            "RESET ROLE");
    ordered.verify(jdbc).execute("DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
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

    verify(jdbc, times(2)).execute("DROP SCHEMA IF EXISTS \"" + out1.resourceName() + "\" CASCADE");
    verify(jdbc, never()).execute(startsWith("DROP ROLE"));

    verify(jdbc, never()).execute( any( ConnectionCallback.class));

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
        ArgumentCaptor.forClass(ConnectionCallback.class);
    verify(jdbc).execute(cb.capture());
    assertThat(runConnectionCallback(cb.getValue()))
        .containsExactly(
            "GRANT \"u1\" TO CURRENT_USER WITH SET TRUE",
            "SET ROLE \"u1\"",
            "DROP OWNED BY \"u1\" CASCADE",
            "RESET ROLE");
    verify(jdbc).execute("DROP ROLE IF EXISTS \"u1\"");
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

    verify(jdbc).execute("CREATE ROLE \"u1\" LOGIN PASSWORD E'a''b'");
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
    verify(jdbc).execute(startsWith("CREATE ROLE \"u\"\"x\" LOGIN PASSWORD E'"));
    verify(jdbc).execute("GRANT USAGE, CREATE ON SCHEMA \"" + schema + "\" TO \"u\"\"x\"");
  }

  @Test
  void acquire_requestedCredentialsUsernameWithHyphen_quotedNotRejected() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    PgSlotSpec spec = new PgSlotSpec("it_x", new PgSeedSpec(List.of()), null);
    spec.setRequestedCredentials(new SlotCredentials("e2e-group", "p1", null));

    AcquireResult out = driver.acquire(shell(slot, spec));

    verify(jdbc).execute("CREATE ROLE \"e2e-group\" LOGIN PASSWORD E'p1'");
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
    ordered
        .verify(jdbc)
        .execute(
            "REVOKE ALL PRIVILEGES ON DATABASE \""
                + DATABASE
                + "\" FROM \"ku_"
                + DERIVED_HEX
                + "\"");
    org.mockito.ArgumentCaptor<ConnectionCallback<?>> cb2 =
        ArgumentCaptor.forClass(ConnectionCallback.class);
    ordered.verify(jdbc).execute(cb2.capture());
    assertThat(runConnectionCallback(cb2.getValue()))
        .containsExactly(
            "GRANT \"ku_" + DERIVED_HEX + "\" TO CURRENT_USER WITH SET TRUE",
            "SET ROLE \"ku_" + DERIVED_HEX + "\"",
            "DROP OWNED BY \"ku_" + DERIVED_HEX + "\" CASCADE",
            "RESET ROLE");
    ordered.verify(jdbc).execute("DROP ROLE IF EXISTS \"ku_" + DERIVED_HEX + "\"");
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
    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "pg-snap-nonexistent"))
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
    verify(jdbc, times(1)).execute("CREATE ROLE \"u1\" LOGIN PASSWORD E'p1'");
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
