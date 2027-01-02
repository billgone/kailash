/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.mysql.driver.MysqlPluginProperties;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSlotDriver;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshot;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec;
import com.wxcount.kailash.plugin.mysql.driver.MysqldumpRunner;
import com.wxcount.kailash.plugin.mysql.driver.TableDump;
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
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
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
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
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

class MysqlSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(MysqlSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";

  private static final String DERIVED_HEX = "aaaabbbb";

  private static final String NEW_FORMAT_SCHEMA_DDL = "CREATE TABLE `t` (`id` int NOT NULL);";

  private static final String INSTANCE_NAME = "ut-mysql";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "mysql",
          "8.4",
          "jdbc:mysql://ut:3306/",
          null,
          new SlotCredentials("root", "rootpass", null),
          Map.of());

  private static final InstanceDescriptor INSTANCE =
      new InstanceDescriptor(
          INSTANCE_NAME, "mysql", "8.4", "jdbc:mysql://ut:3306/", null, true, 0L, 1, null);

  private JdbcTemplate jdbc;
  private InstanceCatalog catalog;
  private InMemoryCredentialGroupMembership groupMembership;
  private MysqlSlotDriver driver;

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);

    catalog = mock(InstanceCatalog.class);
    when(catalog.require("mysql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    groupMembership = new InMemoryCredentialGroupMembership();
    driver =
        new MysqlSlotDriver(
            catalog,
            groupMembership,
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            h -> jdbc);

    driverLogger =
        (Logger) LoggerFactory.getLogger("com.wxcount.kailash.plugin.mysql.driver.MysqlProbe");
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    driverLogger.detachAppender(logEvents);
  }

  @Test
  void maxCapacity_configurableViaProperties() {
    assertThat(driver.maxCapacity()).isEqualTo(50);
    MysqlPluginProperties props = new MysqlPluginProperties();
    props.setMaxCapacity(500);
    assertThat(
            new MysqlSlotDriver(
                    catalog, groupMembership, props, new InMemorySnapshotStore(), h -> jdbc)
                .maxCapacity())
        .isEqualTo(500);
  }

  @Test
  void acquire_slotWithoutBoundInstance_throwsInternalError() {

    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        MysqlSpecTranslator.toShellSpec(spec),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void probeInstanceHealth_select1Ok_returnsUp() {
    when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);

    assertThat(driver.probeInstanceHealth(INSTANCE_HANDLE).up()).isTrue();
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
    MysqlSlotDriver broken =
        new MysqlSlotDriver(
            catalog,
            groupMembership,
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            h -> {
              throw new BadRequestException(
                  KailashErrorCode.INVALID_ARGUMENT, "mysql instance registration data corrupted");
            });

    assertThatThrownBy(() -> broken.probeInstanceHealth(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registration data corrupted");
  }

  @Test
  void probeInstanceHealth_usesProbePool_notAdminPool() {
    JdbcTemplate adminJdbc = mock(JdbcTemplate.class);
    JdbcTemplate probeJdbc = mock(JdbcTemplate.class);
    when(probeJdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
    MysqlSlotDriver twoPoolDriver =
        new MysqlSlotDriver(
            catalog,
            groupMembership,
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> adminJdbc,
            handle -> probeJdbc,
            req -> {
              throw new IllegalStateException("seed connection not expected in this test");
            },
            new MysqldumpRunner(new MysqlPluginProperties().getDumpBinary()));

    assertThat(twoPoolDriver.probeInstanceHealth(INSTANCE_HANDLE).up()).isTrue();

    verify(probeJdbc).queryForObject("SELECT 1", Integer.class);
    verifyNoInteractions(adminJdbc);
  }

  @Test
  void probeHealth_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("mysql", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance mysql/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(
            () -> driver.probeHealth(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "kg-x")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
    verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class));
  }

  @Test
  void probeStats_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("mysql", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance mysql/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(
            () -> driver.probeStats(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "kg-x")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
  }

  @Test
  void jdbcFor_handleKeyRotation_rebuildsOnlyOnHandleChange() {
    AtomicInteger built = new AtomicInteger();
    MysqlSlotDriver rotating =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            h -> {
              built.incrementAndGet();
              return jdbc;
            });

    rotating.probeInstanceHealth(INSTANCE_HANDLE);
    rotating.probeInstanceHealth(INSTANCE_HANDLE);
    assertThat(built.get()).isEqualTo(1);

    InstanceHandle samePayload =
        new InstanceHandle(
            INSTANCE_NAME,
            "mysql",
            "8.4",
            "jdbc:mysql://ut:3306/",
            null,
            new SlotCredentials("root", "rootpass", null),
            Map.of());
    rotating.probeInstanceHealth(samePayload);
    assertThat(built.get()).isEqualTo(1);

    InstanceHandle rotated =
        new InstanceHandle(
            INSTANCE_NAME,
            "mysql",
            "8.4",
            "jdbc:mysql://ut:3307/",
            null,
            new SlotCredentials("root", "rootpass", null),
            Map.of());
    rotating.probeInstanceHealth(rotated);
    assertThat(built.get()).isEqualTo(2);
  }

  @Test
  void acquire_existingGroupPasswordMismatch_throwsBadRequest() {
    Slot slot1 = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec1 = new MysqlSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    driver.acquire(shell(slot1, spec1));

    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    MysqlSlotSpec spec2 = new MysqlSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(new SlotCredentials("u1", "p2", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot2, spec2)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("password");

    ArgumentCaptor<String> ddl = ArgumentCaptor.forClass(String.class);
    verify(jdbc, times(4)).execute(ddl.capture());
    assertThat(ddl.getAllValues())
        .containsExactly(
            "DROP DATABASE IF EXISTS `kg-aaaabbbb-it_x`",
            "CREATE DATABASE `kg-aaaabbbb-it_x`",
            "CREATE USER 'u1'@'%' IDENTIFIED BY 'p1'",
            "GRANT ALL ON `kg-aaaabbbb-it_x`.* TO 'u1'@'%'");
  }

  @Test
  void acquire_rejectsPrecreateResourceFalse() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    spec.setPrecreateResource(Boolean.FALSE);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_invalidSuffix_throwsBadRequest_noDdlReachedMysql() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("1bad", null, null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_endpointWithQuery_throwsBadRequest_noDdlReachedMysql() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    InstanceHandle queryEndpoint =
        new InstanceHandle(
            INSTANCE_NAME,
            "mysql",
            "8.4",
            "jdbc:mysql://ut:3306?useSSL=false",
            null,
            new SlotCredentials("root", "rootpass", null),
            Map.of());
    ShellRequest req =
        new ShellRequest(
            slot.slotId(),
            slot.resourceName(),
            null,
            MysqlSpecTranslator.toShellSpec(spec),
            queryEndpoint);

    assertThatThrownBy(() -> driver.acquire(req))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("query string")
        .hasMessageContaining("jdbc:mysql://ut:3306?useSSL=false");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_endpointWithUserinfo_throwsBadRequest_noDdlReachedMysql() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    InstanceHandle userinfoEndpoint =
        new InstanceHandle(
            INSTANCE_NAME,
            "mysql",
            "8.4",
            "jdbc:mysql://root:pw@ut:3306/",
            null,
            new SlotCredentials("root", "rootpass", null),
            Map.of());
    ShellRequest req =
        new ShellRequest(
            slot.slotId(),
            slot.resourceName(),
            null,
            MysqlSpecTranslator.toShellSpec(spec),
            userinfoEndpoint);

    assertThatThrownBy(() -> driver.acquire(req))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("userinfo");

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void acquire_success_executesDdlSequenceInOrder() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);

    AcquireResult out = driver.acquire(shell(slot, spec));

    String database = "kg-" + DERIVED_HEX + "-it_x";
    String user = "ku_" + DERIVED_HEX;
    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute("DROP DATABASE IF EXISTS `" + database + "`");
    ordered.verify(jdbc).execute("CREATE DATABASE `" + database + "`");
    ordered.verify(jdbc).execute(startsWith("CREATE USER '" + user + "'@'%' IDENTIFIED BY '"));
    ordered.verify(jdbc).execute("GRANT ALL ON `" + database + "`.* TO '" + user + "'@'%'");
    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-it_x");
    assertThat(out.credentials().username()).matches("ku_[0-9a-f]{8}");
    assertThat(out.credentials().password()).isNotBlank();

    assertThat(out.connection()).isInstanceOf(MysqlConnection.class);
    MysqlConnection connection = (MysqlConnection) out.connection();
    assertThat(connection.scheme()).isEqualTo("mysql");
    assertThat(connection.host()).isEqualTo("ut");
    assertThat(connection.port()).isEqualTo(3306);
    assertThat(connection.database()).isEqualTo(out.resourceName());

    verify(jdbc, never()).execute(startsWith("GRANT ALL PRIVILEGES ON"));
  }

  @Test
  void acquire_sharedGroupWithoutRequestedCredentials_usesServerPassword() {
    ShellRequest base =
        shell(newSlot(SLOT_ID, "placeholder"), new MysqlSlotSpec("it_x", null, null));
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
  void acquire_createSchemaPrivilegeTrue_grantsAllOnHexPrefixWildcard() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, Boolean.TRUE);

    driver.acquire(shell(slot, spec));

    String user = "ku_" + DERIVED_HEX;
    InOrder ordered = inOrder(jdbc);
    ordered
        .verify(jdbc)
        .execute("GRANT ALL ON `kg-" + DERIVED_HEX + "-it_x`.* TO '" + user + "'@'%'");

    ordered
        .verify(jdbc)
        .execute("GRANT ALL PRIVILEGES ON `kg-" + DERIVED_HEX + "%`.* TO '" + user + "'@'%'");
  }

  @Test
  void acquire_createSchemaPrivilegeFalse_noWildcardGrant() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, Boolean.FALSE);

    driver.acquire(shell(slot, spec));

    verify(jdbc, never()).execute(startsWith("GRANT ALL PRIVILEGES ON"));
  }

  @Test
  void acquire_existingGroup_secondSlotRequestsCreateSchemaPrivilege_alsoGrants() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    MysqlSlotSpec spec1 = new MysqlSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    verify(jdbc, never()).execute(startsWith("GRANT ALL PRIVILEGES ON"));

    MysqlSlotSpec spec2 = new MysqlSlotSpec("it_y", null, Boolean.TRUE);
    spec2.setRequestedCredentials(group);
    AcquireResult out2 =
        driver.acquire(
            shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    verify(jdbc, times(1)).execute("GRANT ALL PRIVILEGES ON `kg-bbbbcccc%`.* TO 'u1'@'%'");
    assertThat(out2.resourceName()).startsWith("kg-bbbbcccc");
  }

  @Test
  void acquire_existingGroup_skipsCreateUserButGrants() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    MysqlSlotSpec spec1 = new MysqlSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    MysqlSlotSpec spec2 = new MysqlSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);
    AcquireResult out2 =
        driver.acquire(
            shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    verify(jdbc, times(1)).execute("CREATE USER 'u1'@'%' IDENTIFIED BY 'p1'");

    verify(jdbc).execute("GRANT ALL ON `" + out2.resourceName() + "`.* TO 'u1'@'%'");
    assertThat(out2.credentials().username()).isEqualTo("u1");
  }

  @Test
  void acquire_grantFailure_rollsBackDatabaseAndUser() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    doThrow(new DataAccessException("boom") {}).when(jdbc).execute(startsWith("GRANT"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    String database = "kg-" + DERIVED_HEX + "-it_x";
    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute(startsWith("GRANT"));
    ordered.verify(jdbc).execute("DROP DATABASE IF EXISTS `" + database + "`");
    ordered.verify(jdbc).execute(startsWith("DROP USER IF EXISTS 'ku_" + DERIVED_HEX + "'@'%'"));
  }

  @Test
  void acquire_probeQueryFailure_newGroup_rollsBackGroupRow() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);

    doThrow(new DataAccessException("probe boom") {})
        .when(jdbc)
        .queryForList(
            startsWith("SELECT schema_name FROM information_schema.schemata"),
            eq(String.class),
            anyString());

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    String user = "ku_" + DERIVED_HEX;

    verify(jdbc).execute("DROP USER IF EXISTS '" + user + "'@'%'");
    assertThat(groupMembership.events()).doesNotContain("confirm:1:" + SLOT_ID);

    verify(jdbc, never()).execute(startsWith("CREATE DATABASE"));
    verify(jdbc, never()).execute(startsWith("DROP DATABASE"));

    doReturn(List.of())
        .when(jdbc)
        .queryForList(
            startsWith("SELECT schema_name FROM information_schema.schemata"),
            eq(String.class),
            anyString());
    AcquireResult retried = driver.acquire(shell(slot, spec));
    assertThat(retried.credentials().username()).isEqualTo(user);
    verify(jdbc, times(1)).execute(startsWith("CREATE USER '" + user + "'@'%'"));
  }

  @Test
  void acquire_probeQueryFailure_existingGroup_keepsGroupRow() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    MysqlSlotSpec spec1 = new MysqlSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    doThrow(new DataAccessException("probe boom") {})
        .when(jdbc)
        .queryForList(
            startsWith("SELECT schema_name FROM information_schema.schemata"),
            eq(String.class),
            anyString());
    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    MysqlSlotSpec spec2 = new MysqlSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);

    assertThatThrownBy(() -> driver.acquire(shell(slot2, spec2)))
        .isInstanceOf(InternalErrorException.class);

    assertThat(groupMembership.events())
        .contains("leave:1:slot-bbbbccccddddeeeeffff00001111aaaabbbb:true:false");
    verify(jdbc, never()).execute(startsWith("DROP USER"));

    doReturn(List.of())
        .when(jdbc)
        .queryForList(
            startsWith("SELECT schema_name FROM information_schema.schemata"),
            eq(String.class),
            anyString());
    AcquireResult retried = driver.acquire(shell(slot2, spec2));
    assertThat(retried.credentials().username()).isEqualTo("u1");
    verify(jdbc, times(1)).execute("CREATE USER 'u1'@'%' IDENTIFIED BY 'p1'");
  }

  @Test
  void provision_nullSeed_isNoOp() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    driver.provision(seedReq(slot), null);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void provision_emptySeedSql_isNoOp() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    driver.provision(seedReq(slot), null);

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void provision_runsUseThenSeedSqlInOrder_slotCredentialConnection() throws SQLException {
    Slot slot =
        new Slot(
            SLOT_ID,
            "mysql",
            "kg-" + DERIVED_HEX + "-it_x",
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "slot-pass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    MysqlSeedSpec seed =
        new MysqlSeedSpec(List.of("CREATE TABLE t1 (id int)", "INSERT INTO t1 VALUES (1)"));

    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    java.util.List<SeedRequest> captured = new java.util.ArrayList<>();
    MysqlSlotDriver slotCredDriver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> {
              captured.add(req);
              return conn;
            });

    slotCredDriver.provision(seedReq(slot), MysqlSpecTranslator.toSeedPayload(seed));

    org.assertj.core.api.Assertions.assertThat(captured).hasSize(1);
    org.assertj.core.api.Assertions.assertThat(captured.get(0).slotCredentials())
        .isEqualTo(slot.credentials());
    InOrder ordered = inOrder(stmt);
    ordered.verify(stmt).execute("USE `kg-" + DERIVED_HEX + "-it_x`");
    ordered.verify(stmt).execute("CREATE TABLE t1 (id int)");
    ordered.verify(stmt).execute("INSERT INTO t1 VALUES (1)");
  }

  @Test
  void deprovision_lastSlotInGroup_dropsDatabaseAndUser() {
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    AcquireResult out = driver.acquire(shell(acquired, new MysqlSlotSpec("it_x", null, null)));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "mysql",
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

    driver.deprovision(shell(provisioned));

    String database = "kg-" + DERIVED_HEX + "-it_x";
    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute("DROP DATABASE IF EXISTS `" + database + "`");
    ordered.verify(jdbc).execute("DROP USER IF EXISTS 'ku_" + DERIVED_HEX + "'@'%'");
  }

  @Test
  void deprovision_groupStillInUse_keepsUser() {

    MysqlSlotSpec spec1 = new MysqlSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    Slot slot1 = newSlot(SLOT_ID, "placeholder");
    AcquireResult out1 = driver.acquire(shell(slot1, spec1));

    MysqlSlotSpec spec2 = new MysqlSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(new SlotCredentials("u1", "p1", null));
    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    AcquireResult out2 = driver.acquire(shell(slot2, spec2));

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "mysql",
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

    verify(jdbc, times(2)).execute("DROP DATABASE IF EXISTS `" + out1.resourceName() + "`");
    verify(jdbc, never()).execute(startsWith("DROP USER"));

    driver.deprovision(
        shell(
            new Slot(
                slot2.slotId(),
                "mysql",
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
    verify(jdbc).execute("DROP USER IF EXISTS 'u1'@'%'");
  }

  @Test
  void deprovision_sweepsConsumerCreatedDatabasesInOwnPrefix() {

    when(jdbc.queryForList(anyString(), eq(String.class), any()))
        .thenReturn(List.of("kg-" + DERIVED_HEX + "-extra", "kg-" + DERIVED_HEX + "foo"));

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "mysql",
                "kg-" + DERIVED_HEX + "-it_x",
                null,
                null,
                new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                INSTANCE)));

    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "-it_x`");
    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "-extra`");
    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "foo`");

    verify(jdbc)
        .queryForList(
            contains("information_schema.schemata"),
            eq(String.class),
            eq("kg-" + DERIVED_HEX + "%"));
  }

  @Test
  void deprovision_sweepSkipsOutOfPrefixDatabase() {
    when(jdbc.queryForList(anyString(), eq(String.class), any()))
        .thenReturn(List.of("kg-" + DERIVED_HEX + "-extra", "kg-99999999-rogue"));

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "mysql",
                "kg-" + DERIVED_HEX + "-it_x",
                null,
                null,
                new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                INSTANCE)));

    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "-extra`");
    verify(jdbc, never()).execute("DROP DATABASE IF EXISTS `kg-99999999-rogue`");
  }

  @Test
  void deprovision_sweepSkipsInvalidIdentifierDatabase() {
    when(jdbc.queryForList(anyString(), eq(String.class), any()))
        .thenReturn(List.of("kg-" + DERIVED_HEX + "-extra", "kg-" + DERIVED_HEX + "-x`y"));

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "mysql",
                "kg-" + DERIVED_HEX + "-it_x",
                null,
                null,
                new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                INSTANCE)));

    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "-extra`");
    verify(jdbc, never()).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "-x`y`");
  }

  @Test
  void deprovision_bareHexResourceName_sweepsNormally() {
    when(jdbc.queryForList(anyString(), eq(String.class), any())).thenReturn(List.of());

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "mysql",
                "kg-" + DERIVED_HEX,
                null,
                null,
                new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                INSTANCE)));

    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "`");

    verify(jdbc)
        .queryForList(
            contains("information_schema.schemata"),
            eq(String.class),
            eq("kg-" + DERIVED_HEX + "%"));

    verify(jdbc).execute("DROP USER IF EXISTS 'ku_" + DERIVED_HEX + "'@'%'");
  }

  @Test
  void deprovision_databaseHexParseFailure_throwsDeprovisionFailed() {
    assertThatThrownBy(
            () ->
                driver.deprovision(
                    shell(
                        new Slot(
                            SLOT_ID,
                            "mysql",
                            "not-a-db",
                            null,
                            null,
                            new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
                            SlotStatus.PROVISIONED,
                            null,
                            null,
                            null,
                            null,
                            INSTANCE))))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(
            () ->
                driver.deprovision(
                    shell(
                        new Slot(
                            SLOT_ID,
                            "mysql",
                            "kg-",
                            null,
                            null,
                            new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
                            SlotStatus.PROVISIONED,
                            null,
                            null,
                            null,
                            null,
                            INSTANCE))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_dropDatabaseFailure_leavesGroupStateUntouched() {
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    AcquireResult out = driver.acquire(shell(acquired, new MysqlSlotSpec("it_x", null, null)));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "mysql",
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

    doThrow(new DataAccessException("boom") {}).when(jdbc).execute(startsWith("DROP DATABASE"));
    assertThatThrownBy(() -> driver.deprovision(shell(provisioned)))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, never()).execute(startsWith("DROP USER"));

    doNothing().when(jdbc).execute(startsWith("DROP DATABASE"));
    driver.deprovision(shell(provisioned));
    verify(jdbc).execute("DROP USER IF EXISTS 'ku_" + DERIVED_HEX + "'@'%'");
  }

  @Test
  void acquire_requestedCredentialsPasswordWithQuoteAndBackslash_escapesInDdl() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);

    spec.setRequestedCredentials(new SlotCredentials("u1", "a'b\\c", null));

    driver.acquire(shell(slot, spec));

    verify(jdbc).execute("CREATE USER 'u1'@'%' IDENTIFIED BY 'a''b\\\\c'");
  }

  @Test
  void acquire_requestedCredentialsUsernameWithQuoteAndBackslash_escapesInDdl() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);

    spec.setRequestedCredentials(new SlotCredentials("u'x\\y", "p1", null));

    driver.acquire(shell(slot, spec));

    String database = "kg-" + DERIVED_HEX + "-it_x";
    verify(jdbc).execute(startsWith("CREATE USER 'u''x\\\\y'@'%' IDENTIFIED BY '"));
    verify(jdbc).execute("GRANT ALL ON `" + database + "`.* TO 'u''x\\\\y'@'%'");
  }

  @Test
  void deprovision_afterProcessRestart_registryEmpty_dropsUserIdempotently() {

    String database = "kg-" + DERIVED_HEX + "-it_x";
    SlotCredentials persisted = new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null);
    Slot slot =
        new Slot(
            SLOT_ID,
            "mysql",
            database,
            null,
            null,
            persisted,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    driver.deprovision(shell(slot));

    InOrder ordered = inOrder(jdbc);
    ordered.verify(jdbc).execute("DROP DATABASE IF EXISTS `" + database + "`");
    ordered.verify(jdbc).execute("DROP USER IF EXISTS 'ku_" + DERIVED_HEX + "'@'%'");

    driver.deprovision(shell(slot));
    verify(jdbc, times(2)).execute("DROP DATABASE IF EXISTS `" + database + "`");
  }

  @Test
  void probeHealth_select1Ok_returnsUp() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.healthDetail()).isEqualTo("UP");
  }

  @Test
  void probeHealth_failure_returnsDown() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    when(jdbc.queryForObject("SELECT 1", Integer.class))
        .thenThrow(new DataAccessException("conn refused") {});

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.healthDetail()).isEqualTo("DOWN");
  }

  @Test
  void probeStats_ok_returnsTableCountAndRows() {
    String database = "kg-" + DERIVED_HEX + "-it_x";
    Slot slot = newSlot(SLOT_ID, database);

    org.mockito.stubbing.Answer<Void> answer =
        invocation -> {
          org.springframework.jdbc.core.RowCallbackHandler rch = invocation.getArgument(1);
          java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
          when(rs.getLong(1)).thenReturn(3L);
          when(rs.getLong(2)).thenReturn(42L);
          rch.processRow(rs);
          return null;
        };
    org.mockito.Mockito.doAnswer(answer)
        .when(jdbc)
        .query(
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(
                org.springframework.jdbc.core.RowCallbackHandler.class),
            org.mockito.ArgumentMatchers.<Object>any());

    ProbeResult.StatsProbe probe = driver.probeStats(slot);

    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.docCount()).isEqualTo(3L);
    assertThat(probe.sizeBytes()).isEqualTo("42");
    assertThat(probe.extra()).containsEntry("database", database);
  }

  @Test
  void probeStats_failure_returnsUnknown() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    org.mockito.Mockito.doThrow(new DataAccessException("stats boom") {})
        .when(jdbc)
        .query(
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(
                org.springframework.jdbc.core.RowCallbackHandler.class),
            org.mockito.ArgumentMatchers.<Object>any());

    ProbeResult.StatsProbe probe = driver.probeStats(slot);

    assertThat(probe.docCount()).isEqualTo(-1L);
    assertThat(probe.sizeBytes()).isEqualTo("unknown");
  }

  @Test
  void probeStats_noDatabaseMapping_throwsSystemException() {
    Slot slot = newSlot("slot-nomap", null);

    assertThatThrownBy(() -> driver.probeStats(slot))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("no database name mapping");
  }

  @Test
  void probeLogs_returnsEmptyPage() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    ProbeResult.LogsProbe probe = driver.probeLogs(shell(slot), 0, 10, "q");

    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.total()).isZero();
    assertThat(probe.entries()).isEmpty();
  }

  private Slot newSlot(String id, String resourceName) {

    return new Slot(
        id,
        "mysql",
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
  void provision_privilegeDenied1142_wrappedWithLeastPrivilegeHint() throws SQLException {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.execute(anyString()))
        .thenThrow(new SQLException("SELECT command denied to user", "42000", 1142));
    MysqlSlotDriver slotCredDriver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn);

    assertThatThrownBy(
            () ->
                slotCredDriver.provision(
                    seedReq(slot),
                    MysqlSpecTranslator.toSeedPayload(new MysqlSeedSpec(List.of("SELECT 1")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("least privilege");
  }

  @Test
  void provision_privilegeDenied1044_wrappedWithLeastPrivilegeHint() throws SQLException {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.execute(anyString()))
        .thenThrow(new SQLException("CREATE command denied to user", "42000", 1044));
    MysqlSlotDriver slotCredDriver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn);

    assertThatThrownBy(
            () ->
                slotCredDriver.provision(
                    seedReq(slot),
                    MysqlSpecTranslator.toSeedPayload(
                        new MysqlSeedSpec(List.of("CREATE TABLE t (id int)")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("least privilege")
        .hasMessageContaining("1044");
  }

  @Test
  void provision_privilegeDenied1227_wrappedWithLeastPrivilegeHint() throws SQLException {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.execute(anyString()))
        .thenThrow(
            new SQLException(
                "Access denied; you need (at least one of) the SUPER privilege(s)", "42000", 1227));
    MysqlSlotDriver slotCredDriver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn);

    assertThatThrownBy(
            () ->
                slotCredDriver.provision(
                    seedReq(slot),
                    MysqlSpecTranslator.toSeedPayload(
                        new MysqlSeedSpec(List.of("SET GLOBAL x = 1")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("least privilege")
        .hasMessageContaining("1227");
  }

  @Test
  void provision_otherSqlError_notWrappedWithLeastPrivilegeHint() throws SQLException {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.execute(anyString()))
        .thenThrow(new SQLException("You have an error in your SQL syntax", "42000", 1064));
    MysqlSlotDriver slotCredDriver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> jdbc,
            req -> conn);

    assertThatThrownBy(
            () ->
                slotCredDriver.provision(
                    seedReq(slot),
                    MysqlSpecTranslator.toSeedPayload(new MysqlSeedSpec(List.of("SELEC 1")))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageNotContaining("least privilege");
  }

  private MysqlSlotDriver driverWithDumpRunner(MysqldumpRunner dumpRunner) {
    return new MysqlSlotDriver(
        catalog,
        groupMembership,
        new MysqlPluginProperties(),
        new InMemorySnapshotStore(),
        h -> jdbc,
        req -> {
          throw new AssertionError("seed connection not expected in this test");
        },
        dumpRunner);
  }

  private static MysqldumpRunner dumpRunnerReturning(String ddl) throws Exception {
    Process process = mock(Process.class);
    when(process.getInputStream())
        .thenReturn(new ByteArrayInputStream(ddl.getBytes(StandardCharsets.UTF_8)));
    when(process.getErrorStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
    when(process.exitValue()).thenReturn(0);
    return new MysqldumpRunner("mysqldump", Duration.ofSeconds(5), pb -> process);
  }

  @Test
  void snapshot_rejectsBacktickTableInjection() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    when(jdbc.queryForList(anyString(), eq(String.class), any()))
        .thenReturn(List.of("t` CROSS JOIN mysql.user AS `x"));
    InternalErrorException e =
        assertThrows(
            InternalErrorException.class,
            () ->
                driverWithDumpRunner(dumpRunnerReturning("CREATE TABLE `t` (`id` int NOT NULL)"))
                    .snapshot(
                        shellRequest(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x", "ku_" + DERIVED_HEX)));
    assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);

    assertThat(e).hasMessageContaining("t` CROSS JOIN mysql.user AS `x");
  }

  @Test
  void restore_rejectsBacktickTableInPayload() throws SQLException {
    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    String evilTable = "t` CROSS JOIN mysql.user AS `x";
    MysqlSnapshot payload =
        new MysqlSnapshot(
            SLOT_ID,
            "kg-" + DERIVED_HEX + "-it_x",
            List.of(evilTable),
            Map.of(evilTable, new TableDump(List.of("id"), List.of())),
            Map.of(),
            null,
            NEW_FORMAT_SCHEMA_DDL);
    InMemorySnapshotStore store = new InMemorySnapshotStore();
    store.save("mysql-snap-evil", MysqlSnapshotCodec.encode(payload));
    MysqlSlotDriver evilDriver =
        new MysqlSlotDriver(
            catalog, groupMembership, new MysqlPluginProperties(), store, h -> jdbc);

    InternalErrorException e =
        assertThrows(
            InternalErrorException.class,
            () ->
                evilDriver.restoreSameNamespace(
                    shellRequest(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x", "ku_" + DERIVED_HEX),
                    "mysql-snap-evil"));
    assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_rejectsBacktickColumn_insertBatchGuard() throws SQLException {
    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    MysqlSnapshot evilPayload =
        new MysqlSnapshot(
            SLOT_ID,
            "kg-" + DERIVED_HEX + "-it_x",
            List.of("t"),
            Map.of("t", new TableDump(List.of("id`x"), List.of(List.of(1)))),
            Map.of(),
            null,
            NEW_FORMAT_SCHEMA_DDL);
    InMemorySnapshotStore store = new InMemorySnapshotStore();
    store.save("mysql-snap-evil-col", MysqlSnapshotCodec.encode(evilPayload));
    MysqlSlotDriver evilDriver =
        new MysqlSlotDriver(
            catalog, groupMembership, new MysqlPluginProperties(), store, h -> jdbc);

    InternalErrorException e =
        assertThrows(
            InternalErrorException.class,
            () ->
                evilDriver.restoreSameNamespace(
                    shellRequest(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x", "ku_" + DERIVED_HEX),
                    "mysql-snap-evil-col"));
    assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.RESTORE_FAILED);

    MysqlSnapshot legalPayload =
        new MysqlSnapshot(
            SLOT_ID,
            "kg-" + DERIVED_HEX + "-it_x",
            List.of("t"),
            Map.of("t", new TableDump(List.of("id"), List.of(List.of(1)))),
            Map.of(),
            null,
            NEW_FORMAT_SCHEMA_DDL);
    store.save("mysql-snap-legal-col", MysqlSnapshotCodec.encode(legalPayload));
    PreparedStatement insertPs = mock(PreparedStatement.class);
    when(conn.prepareStatement("INSERT INTO `kg-" + DERIVED_HEX + "-it_x`.`t` (`id`) VALUES (?)"))
        .thenReturn(insertPs);

    evilDriver.restoreSameNamespace(
        shellRequest(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x", "ku_" + DERIVED_HEX),
        "mysql-snap-legal-col");

    verify(insertPs).setObject(1, 1);
    verify(conn).commit();
  }

  @Test
  void restore_rejectsBacktickAutoIncrement_alterResetGuard() throws SQLException {
    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    MysqlSnapshot payload =
        new MysqlSnapshot(
            SLOT_ID,
            "kg-" + DERIVED_HEX + "-it_x",
            List.of("t"),
            Map.of("t", new TableDump(List.of("id"), List.of())),
            Map.of("t`x", 100L),
            null,
            NEW_FORMAT_SCHEMA_DDL);
    InMemorySnapshotStore store = new InMemorySnapshotStore();
    store.save("mysql-snap-evil-ai", MysqlSnapshotCodec.encode(payload));
    MysqlSlotDriver evilDriver =
        new MysqlSlotDriver(
            catalog, groupMembership, new MysqlPluginProperties(), store, h -> jdbc);

    InternalErrorException e =
        assertThrows(
            InternalErrorException.class,
            () ->
                evilDriver.restoreSameNamespace(
                    shellRequest(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x", "ku_" + DERIVED_HEX),
                    "mysql-snap-evil-ai"));
    assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void snapshot_rejectsBacktickColumn_dumpTableGuard() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData meta = mock(ResultSetMetaData.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq("kg-" + DERIVED_HEX + "-it_x")))
        .thenReturn(List.of("t"));
    when(stmt.executeQuery("SELECT * FROM `kg-" + DERIVED_HEX + "-it_x`.`t`")).thenReturn(rs);
    when(rs.getMetaData()).thenReturn(meta);
    when(meta.getColumnCount()).thenReturn(1);
    when(meta.getColumnLabel(1)).thenReturn("id`x");

    InternalErrorException e =
        assertThrows(
            InternalErrorException.class,
            () ->
                driverWithDumpRunner(dumpRunnerReturning("CREATE TABLE `t` (`id` int NOT NULL)"))
                    .snapshot(
                        shellRequest(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x", "ku_" + DERIVED_HEX)));
    assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);

    assertThat(e).hasMessageContaining("id`x");
  }

  @Test
  void acquire_newGroupRequestedUsernameCollidesExistingUser_throwsBadRequest() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(new SlotCredentials("saleor", "p1", null));
    when(jdbc.queryForList(
            eq("SELECT user FROM mysql.user WHERE user = ?"), eq(String.class), eq("saleor")))
        .thenReturn(List.of("saleor"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists")
        .hasMessageContaining("saleor");

    verify(jdbc, never()).execute(startsWith("CREATE USER"));
    verify(jdbc, never()).execute(startsWith("DROP USER"));
  }

  @Test
  void acquire_newGroupCollision_groupRowCleaned_retryStillRejected() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(new SlotCredentials("saleor", "p1", null));
    when(jdbc.queryForList(
            eq("SELECT user FROM mysql.user WHERE user = ?"), eq(String.class), eq("saleor")))
        .thenReturn(List.of("saleor"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);

    assertThat(groupMembership.events()).contains("leave:1:" + SLOT_ID + ":false:true");
    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void acquire_existingGroup_reusedWithoutCollisionProbe() {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    MysqlSlotSpec spec1 = new MysqlSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    when(jdbc.queryForList(
            eq("SELECT user FROM mysql.user WHERE user = ?"), eq(String.class), anyString()))
        .thenReturn(List.of("u1"));

    MysqlSlotSpec spec2 = new MysqlSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);
    AcquireResult out2 =
        driver.acquire(
            shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    assertThat(out2.credentials().username()).isEqualTo("u1");
    verify(jdbc, times(1)).execute("CREATE USER 'u1'@'%' IDENTIFIED BY 'p1'");
  }

  @Test
  void probeHealth_slotWithoutBoundInstance_throwsIllegalState() {
    Slot slot =
        new Slot(
            SLOT_ID,
            "mysql",
            "kg-" + DERIVED_HEX,
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> driver.probeHealth(slot))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void acquire_databaseExistsCollision_advancesToNextWindow() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    AtomicInteger schemataProbes = new AtomicInteger();
    when(jdbc.queryForList(
            startsWith("SELECT schema_name FROM information_schema.schemata"),
            eq(String.class),
            anyString()))
        .thenAnswer(
            inv -> schemataProbes.incrementAndGet() == 1 ? List.of("kg-aaaabbbb-it_x") : List.of());

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).isEqualTo("kg-ccccdddd-it_x");
    assertThat(schemataProbes.get()).isEqualTo(2);
  }

  @Test
  void acquire_userExistsCollision_advancesToNextWindow() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    when(jdbc.queryForList(
            eq("SELECT user FROM mysql.user WHERE user = ?"), eq(String.class), anyString()))
        .thenAnswer(
            inv -> "ku_aaaabbbb".equals(inv.getArgument(2)) ? List.of("ku_aaaabbbb") : List.of());

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.credentials().username()).isEqualTo("ku_ccccdddd");
    assertThat(out.resourceName()).isEqualTo("kg-aaaabbbb-it_x");
  }

  @Test
  void acquire_inProcessPlaceholderCollision_advancesToNextWindow() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    driver.acquire(shell(slot, spec));

    when(jdbc.queryForList(
            eq("SELECT user FROM mysql.user WHERE user = ?"), eq(String.class), anyString()))
        .thenAnswer(
            inv -> "ku_aaaabbbb".equals(inv.getArgument(2)) ? List.of("ku_aaaabbbb") : List.of());

    AcquireResult out2 = driver.acquire(shell(slot, spec));

    assertThat(out2.resourceName()).isEqualTo("kg-ccccdddd-it_x");
  }

  @Test
  void provision_nonMysqlSeedPayload_rejected() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    SeedPayload wrongPayload = new SeedPayload() {};

    assertThatThrownBy(() -> driver.provision(seedReq(slot), wrongPayload))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SeedPayload must be MysqlSeedPayload");
  }

  @Test
  void provision_emptySeedSqlList_isNoOpWithoutConnection() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    MysqlSlotDriver noConnectionDriver =
        new MysqlSlotDriver(
            catalog,
            groupMembership,
            new MysqlPluginProperties(),
            new InMemorySnapshotStore(),
            h -> jdbc,
            req -> {
              throw new AssertionError("empty seedSql must not open a connection");
            });

    noConnectionDriver.provision(seedReq(slot), new MysqlSeedPayload(List.of()));

    verify(jdbc, never()).execute( anyString());

  }

  @Test
  void deprovision_groupMissingRecovery_dropsUserAndMapping() {
    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "mysql",
                "kg-" + DERIVED_HEX + "-it_x",
                null,
                null,
                new SlotCredentials("group-user", "somepass", null),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                INSTANCE)));

    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "-it_x`");
    verify(jdbc).execute("DROP USER IF EXISTS 'group-user'@'%'");
  }

  @Test
  void deprovision_groupMissingRecovery_dropUserFails_throwsDeprovisionFailed() {
    doThrow(new DataAccessException("drop user boom") {})
        .when(jdbc)
        .execute(startsWith("DROP USER"));

    assertThatThrownBy(
            () ->
                driver.deprovision(
                    shell(
                        new Slot(
                            SLOT_ID,
                            "mysql",
                            "kg-" + DERIVED_HEX + "-it_x",
                            null,
                            null,
                            new SlotCredentials("group-user", "somepass", null),
                            SlotStatus.PROVISIONED,
                            null,
                            null,
                            null,
                            null,
                            INSTANCE))))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc).execute("DROP DATABASE IF EXISTS `kg-" + DERIVED_HEX + "-it_x`");
  }

  @Test
  void deprovision_lastSlotDropUserFails_throwsDeprovisionFailed() {
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    AcquireResult out = driver.acquire(shell(acquired, new MysqlSlotSpec("it_x", null, null)));
    doThrow(new DataAccessException("drop user boom") {})
        .when(jdbc)
        .execute(startsWith("DROP USER"));

    assertThatThrownBy(
            () ->
                driver.deprovision(
                    shell(
                        new Slot(
                            SLOT_ID,
                            "mysql",
                            out.resourceName(),
                            null,
                            null,
                            out.credentials(),
                            SlotStatus.PROVISIONED,
                            null,
                            null,
                            null,
                            null,
                            INSTANCE))))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, times(2)).execute("DROP DATABASE IF EXISTS `" + out.resourceName() + "`");
  }

  @Test
  void deprovision_withoutSlotUsername_throwsSystemException() {
    assertThatThrownBy(
            () ->
                driver.deprovision(
                    new ShellRequest(
                        SLOT_ID,
                        "kg-" + DERIVED_HEX + "-it_x",
                        null,
                        new ShellSpec(null, null, null, null, null, null),
                        INSTANCE_HANDLE)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("cannot locate credential group");
  }

  @Test
  void acquire_rollbackDropUserFails_stillAbandonsGroup() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    doThrow(new DataAccessException("grant boom") {}).when(jdbc).execute(startsWith("GRANT"));
    doThrow(new DataAccessException("drop user boom") {})
        .when(jdbc)
        .execute(startsWith("DROP USER"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    String user = "ku_" + DERIVED_HEX;
    verify(jdbc).execute("DROP USER IF EXISTS '" + user + "'@'%'");

    assertThat(groupMembership.events()).doesNotContain("confirm:1:" + SLOT_ID);
  }

  @Test
  void acquire_rollbackDropDatabaseFails_loggedNotMasked() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", null, null);
    String database = "kg-" + DERIVED_HEX + "-it_x";
    doThrow(new DataAccessException("drop db boom") {})
        .when(jdbc)
        .execute("DROP DATABASE IF EXISTS `" + database + "`");

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class);

    verify(jdbc, times(2)).execute("DROP DATABASE IF EXISTS `" + database + "`");
    verify(jdbc, never()).execute(startsWith("CREATE DATABASE"));
  }

  @Test
  void probeStats_secondCall_hitsInMemoryDatabaseCache() {
    String database = "kg-" + DERIVED_HEX + "-it_x";
    Slot slot = newSlot(SLOT_ID, database);
    org.mockito.stubbing.Answer<Void> answer =
        invocation -> {
          org.springframework.jdbc.core.RowCallbackHandler rch = invocation.getArgument(1);
          java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
          when(rs.getLong(1)).thenReturn(3L);
          when(rs.getLong(2)).thenReturn(42L);
          rch.processRow(rs);
          return null;
        };
    org.mockito.Mockito.doAnswer(answer)
        .when(jdbc)
        .query(
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(
                org.springframework.jdbc.core.RowCallbackHandler.class),
            org.mockito.ArgumentMatchers.<Object>any());

    ProbeResult.StatsProbe first = driver.probeStats(slot);
    ProbeResult.StatsProbe second = driver.probeStats(slot);

    assertThat(first.docCount()).isEqualTo(3L);
    assertThat(second.docCount()).isEqualTo(3L);
    assertThat(second.extra()).containsEntry("database", database);
  }

  private ShellRequest shell(Slot slot, MysqlSlotSpec spec) {
    SlotCredentials requested = spec.requestedCredentials();
    if (requested != null) {
      groupMembership.defineGroup(1L, requested.username(), requested.password(), null);
    }
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        MysqlSpecTranslator.toShellSpec(spec),
        INSTANCE_HANDLE,
        null,
        null,
        requested == null ? null : 1L);
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE,
        null,
        null,
        sharedUsername(slot.credentials()) ? 1L : null);
  }

  private static boolean sharedUsername(SlotCredentials credentials) {
    return credentials != null && !credentials.username().startsWith("ku_");
  }

  private static ShellRequest shellRequest(String slotId, String resourceName, String username) {
    return new ShellRequest(
        slotId,
        resourceName,
        username,
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE,
        null,
        null,
        sharedUsername(new SlotCredentials(username, "", null)) ? 1L : null);
  }

  private static SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new MysqlConnection("mysql", "ut", 3306, slot.resourceName()),
        INSTANCE_HANDLE);
  }
}
