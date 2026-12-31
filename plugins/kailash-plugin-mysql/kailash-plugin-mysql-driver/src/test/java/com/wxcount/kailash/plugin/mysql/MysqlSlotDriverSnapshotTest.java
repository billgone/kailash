/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.mysql.driver.MysqlPluginProperties;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSlotDriver;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshot;
import com.wxcount.kailash.plugin.mysql.driver.MysqldumpRunner;
import com.wxcount.kailash.plugin.mysql.driver.TableDump;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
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
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MysqlSlotDriverSnapshotTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";

  private static final String DATABASE = "kg-aaaabbbb-it_x";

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
  private MysqlPluginProperties properties;
  private InMemorySnapshotStore store;
  private MysqlSlotDriver driver;

  @BeforeEach
  void setUp() throws Exception {
    jdbc = mock(JdbcTemplate.class);
    properties = new MysqlPluginProperties();
    store = new InMemorySnapshotStore();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("mysql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    driver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            properties,
            store,
            h -> jdbc,
            req -> {
              throw new AssertionError("provision/cross seed connection not expected in this test");
            },
            dumpRunnerReturning("CREATE TABLE `t` (`id` int NOT NULL) ENGINE=InnoDB"));
  }

  @Test
  void snapshot_exceedsMaxBytes_failsFast() throws Exception {
    properties.setSnapshotMaxBytes(10L);
    Slot slot = newSlot(SLOT_ID, DATABASE);

    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("t"));

    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE))).thenReturn(List.of());

    when(jdbc.queryForList(startsWith("SELECT table_name, AUTO_INCREMENT"), eq(DATABASE)))
        .thenReturn(List.of());

    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData meta = mock(ResultSetMetaData.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`t`")).thenReturn(rs);
    when(rs.getMetaData()).thenReturn(meta);
    when(meta.getColumnCount()).thenReturn(1);
    when(meta.getColumnLabel(1)).thenReturn("name");
    when(rs.next()).thenReturn(true, false);
    when(rs.getObject(1)).thenReturn("this-is-a-very-long-value-over-10-bytes");

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("not silently truncated")
        .hasMessageContaining("kailash.plugin.mysql.snapshot-max-bytes");
  }

  @Test
  void snapshot_success_returnsRefAndRestorable() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);

    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("t"));
    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE))).thenReturn(List.of());
    when(jdbc.queryForList(startsWith("SELECT table_name, AUTO_INCREMENT"), eq(DATABASE)))
        .thenReturn(List.of());

    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData meta = mock(ResultSetMetaData.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`t`")).thenReturn(rs);
    when(rs.getMetaData()).thenReturn(meta);
    when(meta.getColumnCount()).thenReturn(2);
    when(meta.getColumnLabel(1)).thenReturn("id");
    when(meta.getColumnLabel(2)).thenReturn("name");
    when(rs.next()).thenReturn(true, true, false);
    when(rs.getObject(1)).thenReturn(1, 2);
    when(rs.getObject(2)).thenReturn("a", "b");

    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("mysql-snap-");

    MysqlSnapshot decoded =
        com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.decode(store.load(ref));
    assertThat(decoded.schemaDdl()).contains("CREATE TABLE `t`");
    assertThat(decoded.tableDdls()).isNull();

    Connection restoreConn = mock(Connection.class);
    Statement restoreStmt = mock(Statement.class);
    PreparedStatement insertPs = mock(PreparedStatement.class);
    when(dataSource.getConnection()).thenReturn(restoreConn);
    when(restoreConn.createStatement()).thenReturn(restoreStmt);
    when(restoreConn.prepareStatement(startsWith("INSERT INTO `" + DATABASE + "`.`t`")))
        .thenReturn(insertPs);

    driver.restoreSameNamespace(shell(slot), ref);

    verify(restoreConn).commit();
  }

  @Test
  void restore_snapshotMissing_throwsBadRequest() {
    Slot slot = newSlot(SLOT_ID, DATABASE);

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "mysql-snap-nonexistent"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist");
  }

  @Test
  void restore_success_executesSqlSequenceInOrder() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);

    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("child", "parent"));
    java.util.Map<String, Object> fkRow = new java.util.HashMap<>();
    fkRow.put("child_table", "child");
    fkRow.put("parent_table", "parent");
    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE)))
        .thenReturn(List.of(fkRow));
    java.util.Map<String, Object> aiRow = new java.util.HashMap<>();
    aiRow.put("table_name", "parent");
    aiRow.put("AUTO_INCREMENT", 100L);
    when(jdbc.queryForList(startsWith("SELECT table_name, AUTO_INCREMENT"), eq(DATABASE)))
        .thenReturn(List.of(aiRow));

    DataSource dataSource = mock(DataSource.class);
    Connection snapConn = mock(Connection.class);
    Statement snapStmt = mock(Statement.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(snapConn);
    when(snapConn.createStatement()).thenReturn(snapStmt);

    ResultSet parentRs = mock(ResultSet.class);
    ResultSetMetaData parentMeta = mock(ResultSetMetaData.class);
    when(snapStmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`parent`")).thenReturn(parentRs);
    when(parentRs.getMetaData()).thenReturn(parentMeta);
    when(parentMeta.getColumnCount()).thenReturn(2);
    when(parentMeta.getColumnLabel(1)).thenReturn("id");
    when(parentMeta.getColumnLabel(2)).thenReturn("val");
    when(parentRs.next()).thenReturn(true, false);
    when(parentRs.getObject(1)).thenReturn(1);
    when(parentRs.getObject(2)).thenReturn("p");

    ResultSet childRs = mock(ResultSet.class);
    ResultSetMetaData childMeta = mock(ResultSetMetaData.class);
    when(snapStmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`child`")).thenReturn(childRs);
    when(childRs.getMetaData()).thenReturn(childMeta);
    when(childMeta.getColumnCount()).thenReturn(2);
    when(childMeta.getColumnLabel(1)).thenReturn("id");
    when(childMeta.getColumnLabel(2)).thenReturn("parent_id");
    when(childRs.next()).thenReturn(true, false);
    when(childRs.getObject(1)).thenReturn(10);
    when(childRs.getObject(2)).thenReturn(1);

    String ref = driver.snapshot(shell(slot));

    Connection restoreConn = mock(Connection.class);
    Statement restoreStmt = mock(Statement.class);
    PreparedStatement parentInsert = mock(PreparedStatement.class);
    PreparedStatement childInsert = mock(PreparedStatement.class);
    when(dataSource.getConnection()).thenReturn(restoreConn);
    when(restoreConn.createStatement()).thenReturn(restoreStmt);
    when(restoreConn.prepareStatement(
            "INSERT INTO `" + DATABASE + "`.`parent` (`id`,`val`) VALUES (?,?)"))
        .thenReturn(parentInsert);
    when(restoreConn.prepareStatement(
            "INSERT INTO `" + DATABASE + "`.`child` (`id`,`parent_id`) VALUES (?,?)"))
        .thenReturn(childInsert);

    driver.restoreSameNamespace(shell(slot), ref);

    InOrder stmtOrder = inOrder(restoreStmt);
    stmtOrder.verify(restoreStmt).execute("SET FOREIGN_KEY_CHECKS=0");
    stmtOrder.verify(restoreStmt).execute("DELETE FROM `" + DATABASE + "`.`child`");
    stmtOrder.verify(restoreStmt).execute("DELETE FROM `" + DATABASE + "`.`parent`");
    stmtOrder
        .verify(restoreStmt)
        .execute("ALTER TABLE `" + DATABASE + "`.`parent` AUTO_INCREMENT = 100");
    stmtOrder.verify(restoreStmt).execute("SET FOREIGN_KEY_CHECKS=1");

    InOrder connOrder = inOrder(restoreConn);
    connOrder.verify(restoreConn).setAutoCommit(false);
    connOrder
        .verify(restoreConn)
        .prepareStatement("INSERT INTO `" + DATABASE + "`.`parent` (`id`,`val`) VALUES (?,?)");
    connOrder
        .verify(restoreConn)
        .prepareStatement("INSERT INTO `" + DATABASE + "`.`child` (`id`,`parent_id`) VALUES (?,?)");
    connOrder.verify(restoreConn).commit();

    verify(parentInsert).setObject(1, 1);
    verify(parentInsert).setObject(2, "p");
    verify(childInsert).setObject(1, 10);
    verify(childInsert).setObject(2, 1);
    verify(parentInsert).executeBatch();
    verify(childInsert).executeBatch();
  }

  @Test
  void restore_insertFailure_rollsBackAndResetsFkChecks() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);

    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("t"));
    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE))).thenReturn(List.of());
    when(jdbc.queryForList(startsWith("SELECT table_name, AUTO_INCREMENT"), eq(DATABASE)))
        .thenReturn(List.of());

    DataSource dataSource = mock(DataSource.class);
    Connection snapConn = mock(Connection.class);
    Statement snapStmt = mock(Statement.class);
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData meta = mock(ResultSetMetaData.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(snapConn);
    when(snapConn.createStatement()).thenReturn(snapStmt);
    when(snapStmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`t`")).thenReturn(rs);
    when(rs.getMetaData()).thenReturn(meta);
    when(meta.getColumnCount()).thenReturn(1);
    when(meta.getColumnLabel(1)).thenReturn("id");
    when(rs.next()).thenReturn(true, false);
    when(rs.getObject(1)).thenReturn(1);

    String ref = driver.snapshot(shell(slot));

    Connection restoreConn = mock(Connection.class);
    Statement restoreStmt = mock(Statement.class);
    PreparedStatement insertPs = mock(PreparedStatement.class);
    when(dataSource.getConnection()).thenReturn(restoreConn);
    when(restoreConn.createStatement()).thenReturn(restoreStmt);
    when(restoreConn.prepareStatement("INSERT INTO `" + DATABASE + "`.`t` (`id`) VALUES (?)"))
        .thenReturn(insertPs);
    doThrow(new java.sql.SQLException("boom")).when(insertPs).executeBatch();

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), ref))
        .isInstanceOf(InternalErrorException.class);

    InOrder stmtOrder = inOrder(restoreStmt);
    stmtOrder.verify(restoreStmt).execute("SET FOREIGN_KEY_CHECKS=0");
    stmtOrder.verify(restoreStmt).execute("DELETE FROM `" + DATABASE + "`.`t`");
    stmtOrder.verify(restoreStmt).execute("SET FOREIGN_KEY_CHECKS=1");
    verify(restoreConn).rollback();
    verify(restoreConn, never()).commit();
  }

  @Test
  void snapshot_storeSaveFails_throwsSnapshotFailed() throws Exception {
    SnapshotStore failingStore = mock(SnapshotStore.class);
    doThrow(new SnapshotStoreException("disk full")).when(failingStore).save(anyString(), any());
    InstanceCatalog failingCatalog = mock(InstanceCatalog.class);
    when(failingCatalog.require("mysql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    MysqlSlotDriver failingDriver =
        new MysqlSlotDriver(
            failingCatalog,
            new InMemoryCredentialGroupMembership(),
            properties,
            failingStore,
            h -> jdbc,
            req -> {
              throw new AssertionError("not expected");
            },
            instance -> {
              throw new AssertionError("not expected");
            },
            dumpRunnerReturning("CREATE TABLE `t` (`id` int NOT NULL) ENGINE=InnoDB"));
    Slot slot = newSlot(SLOT_ID, DATABASE);

    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(mock(Statement.class));

    assertThatThrownBy(() -> failingDriver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void restoreSame_legacyPayload_rejected() {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    MysqlSnapshot legacy = legacyPayload();
    store.save(
        "mysql-snap-legacy",
        com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.encode(legacy));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "mysql-snap-legacy"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("no schema DDL");
  }

  @Test
  void crossRestore_legacyPayloadWithoutSchemaDdl_rejectedWithBadRequest() throws Exception {
    MysqlSnapshot legacy =
        new MysqlSnapshot(
            SLOT_ID,
            DATABASE,
            List.of("t"),
            Map.of("t", new TableDump(List.of("id"), List.of())),
            Map.of(),
            Map.of("t", "CREATE TABLE `t` (`id` int)"),
            null);
    InMemorySnapshotStore store = new InMemorySnapshotStore();
    store.save(
        "mysql-snap-legacy",
        com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.encode(legacy));
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("mysql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    MysqlSlotDriver legacyDriver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            store,
            h -> jdbc,
            req -> {
              throw new AssertionError("cross slot connection must not open for legacy payload");
            },
            dumpRunnerReturning(""));

    assertThatThrownBy(
            () -> legacyDriver.restoreCrossNamespace(seedReq("kg-target999"), "mysql-snap-legacy"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("no schema DDL")
        .hasMessageContaining("fresh snapshot");
  }

  @Test
  void crossRestore_executesStructureThenDataThenTriggers_withFullDbNameRewrite() throws Exception {

    String schemaDdl =
        """
        /*!40101 SET NAMES utf8mb4 */;
        CREATE TABLE `orders` (
          `id` int NOT NULL AUTO_INCREMENT,
          `customer_id` int NOT NULL,
          PRIMARY KEY (`id`),
          CONSTRAINT `fk_o_c` FOREIGN KEY (`customer_id`) REFERENCES `kg-aaaabbbb` (`id`)
        ) ENGINE=InnoDB;
        /*!50001 CREATE ALGORITHM=UNDEFINED */
        /*!50013 DEFINER=`root`@`%` SQL SECURITY DEFINER */
        /*!50001 VIEW `v_orders` AS SELECT * FROM `kg-aaaabbbb`.`orders`*/;
        DELIMITER ;;
        /*!50003 CREATE*/ /*!50020 DEFINER=`root`@`%`*/ /*!50003 PROCEDURE `count_orders`(IN cid INT)
        BEGIN
          SELECT COUNT(*) FROM `orders` WHERE customer_id = cid;
        END */;;
        DELIMITER ;;
        /*!50017 DEFINER=`root`@`%`*/ /*!50003 TRIGGER `orders_bi` BEFORE INSERT ON `orders` FOR EACH ROW SET NEW.customer_id = NEW.customer_id */;;
        DELIMITER ;
        """;
    MysqlSnapshot snap =
        new MysqlSnapshot(
            SLOT_ID,
            "kg-aaaabbbb",
            List.of("orders"),
            Map.of("orders", new TableDump(List.of("id"), List.of(List.of(1)))),
            Map.of("orders", 5L),
            null,
            schemaDdl);
    store.save(
        "mysql-snap-cross",
        com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.encode(snap));

    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("mysql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);

    Connection slotConn = mock(Connection.class);
    Statement slotStmt = mock(Statement.class);
    when(slotConn.createStatement()).thenReturn(slotStmt);
    PreparedStatement insertPs = mock(PreparedStatement.class);
    when(slotConn.prepareStatement("INSERT INTO `kg-target999`.`orders` (`id`) VALUES (?)"))
        .thenReturn(insertPs);
    MysqlSlotDriver crossDriver =
        new MysqlSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            store,
            h -> jdbc,
            req -> slotConn,
            dumpRunnerReturning(""));

    crossDriver.restoreCrossNamespace(seedReq("kg-target999"), "mysql-snap-cross");

    org.mockito.ArgumentCaptor<String> executed = org.mockito.ArgumentCaptor.forClass(String.class);
    verify(slotStmt, org.mockito.Mockito.atLeast(1)).execute(executed.capture());
    assertThat(executed.getAllValues())
        .containsExactly(
            "USE `kg-target999`",
            "SET FOREIGN_KEY_CHECKS=0",
            "/*!40101 SET NAMES utf8mb4 */",
            "CREATE TABLE `orders` (\n"
                + "  `id` int NOT NULL AUTO_INCREMENT,\n"
                + "  `customer_id` int NOT NULL,\n"
                + "  PRIMARY KEY (`id`),\n"
                + "  CONSTRAINT `fk_o_c` FOREIGN KEY (`customer_id`) REFERENCES `kg-target999` (`id`)\n"
                + ") ENGINE=InnoDB",
            "/*!50001 CREATE ALGORITHM=UNDEFINED */\n"
                + "/*!50013  SQL SECURITY DEFINER */\n"
                + "/*!50001 VIEW `v_orders` AS SELECT * FROM `kg-target999`.`orders`*/",
            "/*!50003 CREATE*/ /*!50020 */ /*!50003 PROCEDURE `count_orders`(IN cid INT)\n"
                + "BEGIN\n"
                + "  SELECT COUNT(*) FROM `orders` WHERE customer_id = cid;\n"
                + "END */",
            "SET FOREIGN_KEY_CHECKS=1",
            "SET FOREIGN_KEY_CHECKS=0",
            "DELETE FROM `kg-target999`.`orders`",
            "ALTER TABLE `kg-target999`.`orders` AUTO_INCREMENT = 5",
            "SET FOREIGN_KEY_CHECKS=1",
            "/*!50017 */ /*!50003 TRIGGER `orders_bi` BEFORE INSERT ON `orders` FOR EACH ROW"
                + " SET NEW.customer_id = NEW.customer_id */");

    InOrder connOrder = inOrder(slotConn);
    connOrder.verify(slotConn).setAutoCommit(false);
    connOrder
        .verify(slotConn)
        .prepareStatement("INSERT INTO `kg-target999`.`orders` (`id`) VALUES (?)");
    connOrder.verify(slotConn).commit();
    verify(insertPs).setObject(1, 1);
  }

  @Test
  void snapshot_dataFaceExceedsLimit_failsFast() throws Exception {
    properties.setSnapshotMaxBytes(60L);
    Slot slot = newSlot(SLOT_ID, DATABASE);

    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("t"));
    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE))).thenReturn(List.of());

    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData meta = mock(ResultSetMetaData.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`t`")).thenReturn(rs);
    when(rs.getMetaData()).thenReturn(meta);
    when(meta.getColumnCount()).thenReturn(2);
    when(meta.getColumnLabel(1)).thenReturn("id");
    when(meta.getColumnLabel(2)).thenReturn("name");
    when(rs.next()).thenReturn(true, false);
    when(rs.getObject(1)).thenReturn(null);
    when(rs.getObject(2)).thenReturn("012345678901234567890123456789");

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("already read");
  }

  @Test
  void snapshot_tableListQueryFails_wrappedAsSnapshotFailed() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    DataSource dataSource = mock(DataSource.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(mock(Connection.class));
    doThrow(new DataAccessException("table list boom") {})
        .when(jdbc)
        .queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void snapshot_fkUnknownTableAndSelfReference_areIgnored() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("t"));
    java.util.Map<String, Object> crossDbFk = new java.util.HashMap<>();
    crossDbFk.put("child_table", "t");
    crossDbFk.put("parent_table", "ghost");
    java.util.Map<String, Object> selfFk = new java.util.HashMap<>();
    selfFk.put("child_table", "t");
    selfFk.put("parent_table", "t");
    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE)))
        .thenReturn(List.of(crossDbFk, selfFk));
    when(jdbc.queryForList(startsWith("SELECT table_name, AUTO_INCREMENT"), eq(DATABASE)))
        .thenReturn(List.of());

    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData meta = mock(ResultSetMetaData.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`t`")).thenReturn(rs);
    when(rs.getMetaData()).thenReturn(meta);
    when(meta.getColumnCount()).thenReturn(1);
    when(meta.getColumnLabel(1)).thenReturn("id");
    when(rs.next()).thenReturn(true, false);
    when(rs.getObject(1)).thenReturn(1);

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("mysql-snap-");
    MysqlSnapshot decoded =
        com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.decode(store.load(ref));
    assertThat(decoded.insertOrder()).containsExactly("t");
  }

  @Test
  void snapshot_fkCycle_failsFast() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("a", "b"));
    java.util.Map<String, Object> aToB = new java.util.HashMap<>();
    aToB.put("child_table", "a");
    aToB.put("parent_table", "b");
    java.util.Map<String, Object> bToA = new java.util.HashMap<>();
    bToA.put("child_table", "b");
    bToA.put("parent_table", "a");
    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE)))
        .thenReturn(List.of(aToB, bToA));

    DataSource dataSource = mock(DataSource.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(mock(Connection.class));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("FK cycle detected")
        .hasMessageContaining("sorted 0 of 2");
  }

  @Test
  void crossRestore_seedConnectFails_wrapsAsRestoreFailed() throws Exception {
    MysqlSnapshot snap =
        new MysqlSnapshot(
            SLOT_ID,
            "kg-aaaabbbb",
            List.of("orders"),
            Map.of("orders", new TableDump(List.of("id"), List.of())),
            Map.of(),
            null,
            "CREATE TABLE `orders` (`id` int NOT NULL);");
    store.save(
        "mysql-snap-cross-fail",
        com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.encode(snap));
    InstanceCatalog failCatalog = mock(InstanceCatalog.class);
    when(failCatalog.require("mysql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    MysqlSlotDriver failingDriver =
        new MysqlSlotDriver(
            failCatalog,
            new InMemoryCredentialGroupMembership(),
            new MysqlPluginProperties(),
            store,
            h -> jdbc,
            req -> {
              throw new java.sql.SQLException("slot connect refused");
            },
            dumpRunnerReturning(""));

    assertThatThrownBy(
            () ->
                failingDriver.restoreCrossNamespace(
                    seedReq("kg-target777"), "mysql-snap-cross-fail"))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_corruptPayload_wrappedAsRestoreFailed() {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    store.save("mysql-snap-corrupt", "not-json".getBytes(StandardCharsets.UTF_8));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "mysql-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("corrupt or unreadable")
        .hasMessageContaining("mysql-snap-corrupt");
  }

  @Test
  void restore_unknownTypeTag_wrappedAsRestoreFailed() {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    String payloadJson =
        "{\"slotId\":\""
            + SLOT_ID
            + "\",\"database\":\""
            + DATABASE
            + "\","
            + "\"insertOrder\":[\"t\"],"
            + "\"tables\":{\"t\":{\"columns\":[\"id\"],"
            + "\"rows\":[[{\"type\":\"MYSTERY_TAG\",\"value\":\"1\"}]]}},"
            + "\"autoIncrements\":{},\"tableDdls\":null,"
            + "\"schemaDdl\":\""
            + NEW_FORMAT_SCHEMA_DDL
            + "\"}";
    store.save("mysql-snap-unknown-tag", payloadJson.getBytes(StandardCharsets.UTF_8));

    InternalErrorException ex =
        catchThrowableOfType(
            InternalErrorException.class,
            () -> driver.restoreSameNamespace(shell(slot), "mysql-snap-unknown-tag"));

    assertThat(ex.getErrorCode()).isEqualTo(SlotErrorCode.RESTORE_FAILED);
    assertThat(ex)
        .hasMessageContaining("corrupt or unreadable")
        .hasMessageContaining("mysql-snap-unknown-tag")
        .hasCauseInstanceOf(InternalErrorException.class)
        .hasRootCauseMessage("unknown type tag in snapshot payload: MYSTERY_TAG");
  }

  @Test
  void snapshot_unsupportedJdbcType_wrappedAsSnapshotFailed() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    when(jdbc.queryForList(
            startsWith("SELECT table_name FROM information_schema.tables"),
            eq(String.class),
            eq(DATABASE)))
        .thenReturn(List.of("t"));
    when(jdbc.queryForList(startsWith("SELECT"), eq(DATABASE), eq(DATABASE))).thenReturn(List.of());
    when(jdbc.queryForList(startsWith("SELECT table_name, AUTO_INCREMENT"), eq(DATABASE)))
        .thenReturn(List.of());
    DataSource dataSource = mock(DataSource.class);
    Connection conn = mock(Connection.class);
    Statement stmt = mock(Statement.class);
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData meta = mock(ResultSetMetaData.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(conn);
    when(conn.createStatement()).thenReturn(stmt);
    when(stmt.executeQuery("SELECT * FROM `" + DATABASE + "`.`t`")).thenReturn(rs);
    when(rs.getMetaData()).thenReturn(meta);
    when(meta.getColumnCount()).thenReturn(1);
    when(meta.getColumnLabel(1)).thenReturn("id");
    when(rs.next()).thenReturn(true, false);
    when(rs.getObject(1)).thenReturn(java.util.UUID.randomUUID());

    InternalErrorException ex =
        catchThrowableOfType(InternalErrorException.class, () -> driver.snapshot(shell(slot)));

    assertThat(ex.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    assertThat(ex)
        .hasMessageContaining("encode/store failed")
        .hasCauseInstanceOf(InternalErrorException.class)
        .hasRootCauseMessage("unsupported JDBC type in snapshot: java.util.UUID");
  }

  @Test
  void restore_insertOrderReferencesMissingDump_failsFast() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    MysqlSnapshot payload =
        new MysqlSnapshot(
            SLOT_ID, DATABASE, List.of("ghost"), Map.of(), Map.of(), null, NEW_FORMAT_SCHEMA_DDL);
    store.save(
        "mysql-snap-ghost",
        com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.encode(payload));

    Connection restoreConn = mock(Connection.class);
    Statement restoreStmt = mock(Statement.class);
    DataSource dataSource = mock(DataSource.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(restoreConn);
    when(restoreConn.createStatement()).thenReturn(restoreStmt);

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "mysql-snap-ghost"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("insertOrder references missing dump")
        .hasMessageContaining("ghost");
  }

  @Test
  void restore_rollbackAndCloseFailures_swallowedWithWarn() throws Exception {
    Slot slot = newSlot(SLOT_ID, DATABASE);
    MysqlSnapshot payload =
        new MysqlSnapshot(
            SLOT_ID,
            DATABASE,
            List.of("t"),
            Map.of("t", new TableDump(List.of("id"), List.of())),
            Map.of(),
            null,
            NEW_FORMAT_SCHEMA_DDL);
    store.save(
        "mysql-snap-t", com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec.encode(payload));

    Connection restoreConn = mock(Connection.class);
    Statement restoreStmt = mock(Statement.class);
    DataSource dataSource = mock(DataSource.class);
    when(jdbc.getDataSource()).thenReturn(dataSource);
    when(dataSource.getConnection()).thenReturn(restoreConn);
    when(restoreConn.createStatement()).thenReturn(restoreStmt);

    doThrow(new java.sql.SQLException("fk0 boom"))
        .when(restoreStmt)
        .execute("SET FOREIGN_KEY_CHECKS=0");
    doThrow(new java.sql.SQLException("rollback boom")).when(restoreConn).rollback();
    doThrow(new java.sql.SQLException("close boom")).when(restoreConn).close();

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "mysql-snap-t"))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    verify(restoreConn).rollback();
    verify(restoreConn).close();
    verify(restoreStmt, never()).execute("SET FOREIGN_KEY_CHECKS=1");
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

  private static MysqlSnapshot legacyPayload() {
    return new MysqlSnapshot(
        SLOT_ID,
        "kg-legacydb",
        List.of("t"),
        Map.of("t", new TableDump(List.of("id"), List.of(List.of(1)))),
        Map.of(),
        Map.of("t", "CREATE TABLE `kg-legacydb`.`t` (`id` int NOT NULL) ENGINE=InnoDB"),
        null);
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

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE);
  }

  private static SeedRequest seedReq(String database) {
    return new SeedRequest(
        SLOT_ID,
        database,
        new SlotCredentials("ku_aaaabbbb", "slotpass", null),
        null,
        INSTANCE_HANDLE);
  }
}
