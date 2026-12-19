/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.agentcore.kernel.FileSystemSnapshotStore;
import com.wxcount.kailash.plugin.pg.driver.PgDump18BinaryFixture;
import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
import com.wxcount.kailash.plugin.pg.driver.PgSnapshot;
import com.wxcount.kailash.plugin.pg.driver.PgSnapshotCodec;
import com.wxcount.kailash.plugin.pg.driver.PostgresSlotDriver;
import com.wxcount.kailash.plugin.pg.driver.SharedPgContainer;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresSlotDriverSnapshotTest {

  private static final String INSTANCE_NAME = "ut-pg";

  private static final String TEST_SLOT_ROLE = "kg_ut_snapshot_role";

  private JdbcTemplate jdbc;
  private PostgresSlotDriver driver;
  private InMemorySnapshotStore snapshotStore;
  private InstanceHandle handle;
  private PgPluginProperties properties;

  @BeforeAll
  void setUp() {
    SharedPgContainer pg = SharedPgContainer.getInstance();
    pg.start();
    this.jdbc = new JdbcTemplate(pg.getDataSource());

    jdbc.execute("DROP ROLE IF EXISTS " + TEST_SLOT_ROLE);
    jdbc.execute("CREATE ROLE " + TEST_SLOT_ROLE);
    this.handle =
        new InstanceHandle(
            INSTANCE_NAME,
            "postgresql",
            "18",
            pg.getEndpoint(),
            null,
            new SlotCredentials("kailash", "kailash", null),
            Map.of());
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("postgresql", INSTANCE_NAME)).thenReturn(handle);
    this.snapshotStore = new InMemorySnapshotStore();

    this.properties = new PgPluginProperties();
    this.properties.setDumpBinary(PgDump18BinaryFixture.bootstrap());
    this.driver =
        new PostgresSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            properties,
            snapshotStore,
            h -> jdbc,
            new SimpleMeterRegistry());
  }

  @AfterAll
  void tearDown() {
    SharedPgContainer.getInstance().stop();
  }

  @Test
  void snapshot_restore_roundTrip() {
    String schema = "test_schema_round";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".t (id INT, name VARCHAR(50))");
    jdbc.update("INSERT INTO " + schema + ".t VALUES (1,'a'),(2,'b'),(3,'c')");

    Slot slot = newSlot("s-round-1", schema);
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("pg-snap-");

    jdbc.update("UPDATE " + schema + ".t SET name='MODIFIED' WHERE id=2");
    List<Map<String, Object>> beforeRestore =
        jdbc.queryForList("SELECT id, name FROM " + schema + ".t ORDER BY id");
    assertThat(beforeRestore)
        .containsExactly(
            Map.of("id", 1, "name", "a"),
            Map.of("id", 2, "name", "MODIFIED"),
            Map.of("id", 3, "name", "c"));

    driver.restoreSameNamespace(shell(slot), ref);

    List<Map<String, Object>> afterRestore =
        jdbc.queryForList("SELECT id, name FROM " + schema + ".t ORDER BY id");
    assertThat(afterRestore)
        .containsExactly(
            Map.of("id", 1, "name", "a"),
            Map.of("id", 2, "name", "b"),
            Map.of("id", 3, "name", "c"));
  }

  @Test
  void restore_truncatesTablesCascade() {
    String schema = "test_schema_cascade";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".parent (id INT PRIMARY KEY, val VARCHAR(10))");
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".child (id INT PRIMARY KEY, parent_id INT REFERENCES "
            + schema
            + ".parent(id))");
    jdbc.update("INSERT INTO " + schema + ".parent VALUES (1,'p1'),(2,'p2')");
    jdbc.update("INSERT INTO " + schema + ".child VALUES (10,1),(20,2)");

    Slot slot = newSlot("s-cascade-1", schema);
    String ref = driver.snapshot(shell(slot));

    jdbc.update("INSERT INTO " + schema + ".parent VALUES (3,'p3')");
    jdbc.update("UPDATE " + schema + ".child SET parent_id=2 WHERE id=10");
    jdbc.update("INSERT INTO " + schema + ".child VALUES (30,3)");

    driver.restoreSameNamespace(shell(slot), ref);

    List<Map<String, Object>> parents =
        jdbc.queryForList("SELECT id, val FROM " + schema + ".parent ORDER BY id");
    assertThat(parents).containsExactly(Map.of("id", 1, "val", "p1"), Map.of("id", 2, "val", "p2"));

    List<Map<String, Object>> children =
        jdbc.queryForList("SELECT id, parent_id FROM " + schema + ".child ORDER BY id");
    assertThat(children)
        .containsExactly(Map.of("id", 10, "parent_id", 1), Map.of("id", 20, "parent_id", 2));
  }

  @Test
  void snapshot_restore_roundTripWithSequence() {
    String schema = "test_schema_seq";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".t (id INT)");
    jdbc.execute("CREATE SEQUENCE " + schema + ".my_seq START 1");

    jdbc.queryForObject("SELECT nextval('" + schema + ".my_seq')", Long.class);
    jdbc.queryForObject("SELECT nextval('" + schema + ".my_seq')", Long.class);
    jdbc.queryForObject("SELECT nextval('" + schema + ".my_seq')", Long.class);

    Slot slot = newSlot("s-seq-1", schema);
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("pg-snap-");

    jdbc.execute("SELECT setval('" + schema + ".my_seq', 10, true)");

    driver.restoreSameNamespace(shell(slot), ref);

    Long lastValue =
        jdbc.queryForObject("SELECT last_value FROM " + schema + ".my_seq", Long.class);
    assertThat(lastValue).isEqualTo(3L);
  }

  @Test
  void snapshot_restore_crossInstance_viaSharedFileSystemStore(@TempDir Path tempDir) {
    String schema = "test_schema_xinst";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".t (id INT, name VARCHAR(50))");
    jdbc.update("INSERT INTO " + schema + ".t VALUES (1,'a'),(2,'b')");

    FileSystemSnapshotStore sharedStore = new FileSystemSnapshotStore(tempDir, Long.MAX_VALUE);

    Slot slot = newSlot("s-xinst-1", schema);
    PostgresSlotDriver driverA = newDriver(sharedStore);
    PostgresSlotDriver driverB = newDriver(sharedStore);

    String ref = driverA.snapshot(shell(slot));
    assertThat(ref).startsWith("pg-snap-");

    jdbc.update("INSERT INTO " + schema + ".t VALUES (3,'c')");

    driverB.restoreSameNamespace(shell(slot), ref);

    List<Map<String, Object>> afterRestore =
        jdbc.queryForList("SELECT id, name FROM " + schema + ".t ORDER BY id");
    assertThat(afterRestore)
        .containsExactly(Map.of("id", 1, "name", "a"), Map.of("id", 2, "name", "b"));
  }

  @Test
  void snapshot_restore_bidiFkCycleDeferred() throws SQLException {
    String schema = "test_schema_cyc_def";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".a (id INT PRIMARY KEY, b_id INT)");
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".b (id INT PRIMARY KEY, a_id INT REFERENCES "
            + schema
            + ".a(id) DEFERRABLE INITIALLY DEFERRED)");
    jdbc.execute(
        "ALTER TABLE "
            + schema
            + ".a ADD FOREIGN KEY (b_id) REFERENCES "
            + schema
            + ".b(id) DEFERRABLE INITIALLY DEFERRED");

    insertInSingleDeferredTxn(
        "INSERT INTO " + schema + ".a VALUES (1, 1)", "INSERT INTO " + schema + ".b VALUES (1, 1)");

    Slot slot = newSlot("s-cyc-def-1", schema);
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("pg-snap-");

    jdbc.update("UPDATE " + schema + ".a SET b_id = NULL WHERE id = 1");
    jdbc.update("DELETE FROM " + schema + ".b");
    jdbc.update("INSERT INTO " + schema + ".a VALUES (2, NULL)");

    driver.restoreSameNamespace(shell(slot), ref);

    List<Map<String, Object>> aRows =
        jdbc.queryForList("SELECT id, b_id FROM " + schema + ".a ORDER BY id");
    assertThat(aRows).containsExactly(Map.of("id", 1, "b_id", 1));
    List<Map<String, Object>> bRows =
        jdbc.queryForList("SELECT id, a_id FROM " + schema + ".b ORDER BY id");
    assertThat(bRows).containsExactly(Map.of("id", 1, "a_id", 1));
  }

  @Test
  void snapshot_restore_cycleInitiallyImmediate() throws SQLException {
    String schema = "test_schema_cyc_imm";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".p_parent (id INT PRIMARY KEY, c_id INT)");
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".c_child (id INT PRIMARY KEY, p_id INT REFERENCES "
            + schema
            + ".p_parent(id) DEFERRABLE INITIALLY IMMEDIATE)");
    jdbc.execute(
        "ALTER TABLE "
            + schema
            + ".p_parent ADD FOREIGN KEY (c_id) REFERENCES "
            + schema
            + ".c_child(id) DEFERRABLE INITIALLY IMMEDIATE");

    insertInSingleDeferredTxn(
        "INSERT INTO " + schema + ".p_parent VALUES (1, 1)",
        "INSERT INTO " + schema + ".c_child VALUES (1, 1)");

    Slot slot = newSlot("s-cyc-imm-1", schema);
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("pg-snap-");

    jdbc.update("UPDATE " + schema + ".p_parent SET c_id = NULL WHERE id = 1");
    jdbc.update("DELETE FROM " + schema + ".c_child");
    jdbc.update("INSERT INTO " + schema + ".p_parent VALUES (2, NULL)");

    driver.restoreSameNamespace(shell(slot), ref);

    List<Map<String, Object>> parents =
        jdbc.queryForList("SELECT id, c_id FROM " + schema + ".p_parent ORDER BY id");
    assertThat(parents).containsExactly(Map.of("id", 1, "c_id", 1));
    List<Map<String, Object>> children =
        jdbc.queryForList("SELECT id, p_id FROM " + schema + ".c_child ORDER BY id");
    assertThat(children).containsExactly(Map.of("id", 1, "p_id", 1));
  }

  @Test
  void snapshot_restore_nonDeferrableCycle_dropReAdd() {
    String schema = "test_schema_cyc_ndf";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".a (id INT PRIMARY KEY, b_id INT)");
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".b (id INT PRIMARY KEY, a_id INT CONSTRAINT fk_b_a REFERENCES "
            + schema
            + ".a(id))");
    jdbc.execute(
        "ALTER TABLE "
            + schema
            + ".a ADD CONSTRAINT fk_a_b FOREIGN KEY (b_id) REFERENCES "
            + schema
            + ".b(id)");

    jdbc.update("INSERT INTO " + schema + ".a (id, b_id) VALUES (1, NULL)");
    jdbc.update("INSERT INTO " + schema + ".b (id, a_id) VALUES (1, 1)");
    jdbc.update("UPDATE " + schema + ".a SET b_id = 1 WHERE id = 1");

    Slot slot = newSlot("s-cyc-ndf-1", schema);
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("pg-snap-");

    jdbc.update("UPDATE " + schema + ".a SET b_id = NULL WHERE id = 1");
    jdbc.update("DELETE FROM " + schema + ".b");

    driver.restoreSameNamespace(shell(slot), ref);

    List<Map<String, Object>> aRows =
        jdbc.queryForList("SELECT id, b_id FROM " + schema + ".a ORDER BY id");
    assertThat(aRows).containsExactly(Map.of("id", 1, "b_id", 1));
    List<Map<String, Object>> bRows =
        jdbc.queryForList("SELECT id, a_id FROM " + schema + ".b ORDER BY id");
    assertThat(bRows).containsExactly(Map.of("id", 1, "a_id", 1));

    List<Map<String, Object>> fkRows =
        jdbc.queryForList(
            "SELECT con.conname, con.condeferrable FROM pg_constraint con "
                + "JOIN pg_class c ON c.oid = con.conrelid "
                + "JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = '"
                + schema
                + "' AND con.contype = 'f'");
    Map<String, Object> deferrableByName = new HashMap<>();
    for (Map<String, Object> row : fkRows) {
      deferrableByName.put((String) row.get("conname"), row.get("condeferrable"));
    }
    assertThat(deferrableByName).containsOnlyKeys("fk_b_a", "fk_a_b");
    assertThat(deferrableByName.get("fk_b_a")).isEqualTo(false);
    assertThat(deferrableByName.get("fk_a_b")).isEqualTo(false);
  }

  @Test
  void snapshot_restore_multiCycleNested() throws SQLException {
    String schema = "test_schema_cyc_multi";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);

    jdbc.execute("CREATE TABLE " + schema + ".a1 (id INT PRIMARY KEY, a2_id INT)");
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".a2 (id INT PRIMARY KEY, a1_id INT REFERENCES "
            + schema
            + ".a1(id) DEFERRABLE INITIALLY DEFERRED)");
    jdbc.execute(
        "ALTER TABLE "
            + schema
            + ".a1 ADD FOREIGN KEY (a2_id) REFERENCES "
            + schema
            + ".a2(id) DEFERRABLE INITIALLY DEFERRED");

    jdbc.execute("CREATE TABLE " + schema + ".c1 (id INT PRIMARY KEY, c2_id INT)");
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".c2 (id INT PRIMARY KEY, c1_id INT REFERENCES "
            + schema
            + ".c1(id) DEFERRABLE INITIALLY DEFERRED)");
    jdbc.execute(
        "ALTER TABLE "
            + schema
            + ".c1 ADD FOREIGN KEY (c2_id) REFERENCES "
            + schema
            + ".c2(id) DEFERRABLE INITIALLY DEFERRED");

    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".e (id INT PRIMARY KEY, a1_id INT REFERENCES "
            + schema
            + ".a1(id))");
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".f (id INT PRIMARY KEY, e_id INT REFERENCES "
            + schema
            + ".e(id))");

    insertInSingleDeferredTxn(
        "INSERT INTO " + schema + ".a1 VALUES (1, 1)",
        "INSERT INTO " + schema + ".a2 VALUES (1, 1)",
        "INSERT INTO " + schema + ".c1 VALUES (5, 5)",
        "INSERT INTO " + schema + ".c2 VALUES (5, 5)");

    jdbc.update("INSERT INTO " + schema + ".e VALUES (10, 1)");
    jdbc.update("INSERT INTO " + schema + ".f VALUES (100, 10)");

    Slot slot = newSlot("s-cyc-multi-1", schema);
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("pg-snap-");

    jdbc.update("DELETE FROM " + schema + ".f");
    jdbc.update("DELETE FROM " + schema + ".e");
    jdbc.update("UPDATE " + schema + ".a1 SET a2_id = NULL WHERE id = 1");
    jdbc.update("DELETE FROM " + schema + ".a2");
    jdbc.update("UPDATE " + schema + ".c2 SET c1_id = NULL WHERE id = 5");
    jdbc.update("DELETE FROM " + schema + ".c1");

    driver.restoreSameNamespace(shell(slot), ref);

    List<Map<String, Object>> a1Rows =
        jdbc.queryForList("SELECT id, a2_id FROM " + schema + ".a1 ORDER BY id");
    assertThat(a1Rows).containsExactly(Map.of("id", 1, "a2_id", 1));
    List<Map<String, Object>> a2Rows =
        jdbc.queryForList("SELECT id, a1_id FROM " + schema + ".a2 ORDER BY id");
    assertThat(a2Rows).containsExactly(Map.of("id", 1, "a1_id", 1));
    List<Map<String, Object>> c1Rows =
        jdbc.queryForList("SELECT id, c2_id FROM " + schema + ".c1 ORDER BY id");
    assertThat(c1Rows).containsExactly(Map.of("id", 5, "c2_id", 5));
    List<Map<String, Object>> c2Rows =
        jdbc.queryForList("SELECT id, c1_id FROM " + schema + ".c2 ORDER BY id");
    assertThat(c2Rows).containsExactly(Map.of("id", 5, "c1_id", 5));
    List<Map<String, Object>> eRows =
        jdbc.queryForList("SELECT id, a1_id FROM " + schema + ".e ORDER BY id");
    assertThat(eRows).containsExactly(Map.of("id", 10, "a1_id", 1));
    List<Map<String, Object>> fRows =
        jdbc.queryForList("SELECT id, e_id FROM " + schema + ".f ORDER BY id");
    assertThat(fRows).containsExactly(Map.of("id", 100, "e_id", 10));
  }

  @Test
  void snapshot_identitySequence_collectedInPayload() {
    String schema = "test_schema_identity";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute(
        "CREATE TABLE "
            + schema
            + ".orders (id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,"
            + " code VARCHAR(32))");
    jdbc.update("INSERT INTO " + schema + ".orders (code) VALUES ('a'), ('b'), ('c')");

    Slot slot = newSlot("s-identity-1", schema);
    String ref = driver.snapshot(shell(slot));
    PgSnapshot snap = PgSnapshotCodec.decode(snapshotStore.load(ref));

    assertThat(snap.sequences())
        .as("identity sequences are captured into the payload (gap A - pg_sequences collection)")
        .containsKey("orders_id_seq");
  }

  @Test
  void restoreSameNamespace_identityPosition_resetsToSnapshotPoint() {
    String schema = "test_schema_idreset";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute(
        "CREATE TABLE " + schema + ".orders (id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
    jdbc.update("INSERT INTO " + schema + ".orders VALUES (DEFAULT), (DEFAULT), (DEFAULT)");

    Slot slot = newSlot("s-idreset-1", schema);
    String ref = driver.snapshot(shell(slot));

    jdbc.update("INSERT INTO " + schema + ".orders VALUES (DEFAULT), (DEFAULT)");

    driver.restoreSameNamespace(shell(slot), ref);

    jdbc.update("INSERT INTO " + schema + ".orders VALUES (DEFAULT)");
    Long nextId = jdbc.queryForObject("SELECT max(id) FROM " + schema + ".orders", Long.class);
    assertThat(nextId)
        .as("after rollback the identity position = snapshot point (3), new INSERT gets 4")
        .isEqualTo(4L);
  }

  @Test
  void restoreSameNamespace_legacyPayloadWithoutSchemaDdl_restoresNormally() {
    String schema = "test_schema_legacy";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".t (id INT, name VARCHAR(50))");
    jdbc.execute("CREATE SEQUENCE " + schema + ".s START 1");

    String legacyJson =
        "{\"slotId\":\"s-legacy-1\",\"schema\":\""
            + schema
            + "\","
            + "\"tableDumps\":{\"t\":\"id,name\\n1,alpha\\n2,beta\\n\"},"
            + "\"sequences\":{\"s\":{\"lastValue\":42,\"isCalled\":true}},"
            + "\"insertOrder\":[\"t\"],"
            + "\"tableDdls\":{\"t\":\"CREATE TABLE t (id int)\"}}";
    snapshotStore.save("pg-snap-legacy-ut", legacyJson.getBytes(StandardCharsets.UTF_8));

    Slot slot = newSlot("s-legacy-1", schema);

    jdbc.update("INSERT INTO " + schema + ".t VALUES (3, 'dirty')");

    driver.restoreSameNamespace(shell(slot), "pg-snap-legacy-ut");

    assertThat(jdbc.queryForList("SELECT id, name FROM " + schema + ".t ORDER BY id"))
        .containsExactly(Map.of("id", 1, "name", "alpha"), Map.of("id", 2, "name", "beta"));
    assertThat(
            ((Number)
                    jdbc.queryForMap("SELECT last_value, is_called FROM " + schema + ".s")
                        .get("last_value"))
                .longValue())
        .isEqualTo(42L);
  }

  @Test
  void restoreSameNamespace_firstStatementIsQuotedSearchPath() {
    String schema = "test_schema_quote";
    cleanupSchema(schema);
    jdbc.execute("CREATE SCHEMA " + schema);
    jdbc.execute("CREATE TABLE " + schema + ".t (id INT, name VARCHAR(50))");
    jdbc.update("INSERT INTO " + schema + ".t VALUES (1,'a'),(2,'b')");

    Slot slot = newSlot("s-quote-1", schema);
    String ref = driver.snapshot(shell(slot));

    jdbc.update("UPDATE " + schema + ".t SET name='MODIFIED' WHERE id=2");

    RecordingDataSource recording =
        new RecordingDataSource(SharedPgContainer.getInstance().getDataSource());
    PostgresSlotDriver recordingDriver = newDriverWithJdbc(h -> new JdbcTemplate(recording));

    recordingDriver.restoreSameNamespace(shell(slot), ref);

    assertThat(recording.statements)
        .containsExactly(
            "SET search_path TO \"" + schema + "\"", "TRUNCATE TABLE " + schema + ".t CASCADE");
    assertThat(jdbc.queryForList("SELECT id, name FROM " + schema + ".t ORDER BY id"))
        .containsExactly(Map.of("id", 1, "name", "a"), Map.of("id", 2, "name", "b"));
  }

  private static final class RecordingDataSource implements DataSource {

    private final DataSource delegate;

    private final List<String> statements = new ArrayList<>();

    private RecordingDataSource(DataSource delegate) {
      this.delegate = delegate;
    }

    @Override
    public Connection getConnection() throws SQLException {
      return recordingConnection(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      return recordingConnection(delegate.getConnection(username, password));
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
      return delegate.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
      delegate.setLogWriter(out);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
      return delegate.getLoginTimeout();
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
      delegate.setLoginTimeout(seconds);
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      return delegate.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
      return delegate.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
      return delegate.isWrapperFor(iface);
    }

    private Connection recordingConnection(Connection real) {
      return (Connection)
          Proxy.newProxyInstance(
              Connection.class.getClassLoader(),
              new Class<?>[] {Connection.class},
              (proxy, method, args) -> {
                if ("createStatement".equals(method.getName()) && args == null) {
                  Statement realStmt = (Statement) method.invoke(real);
                  return recordingStatement(realStmt);
                }
                return method.invoke(real, args);
              });
    }

    private Statement recordingStatement(Statement real) {
      return (Statement)
          Proxy.newProxyInstance(
              Statement.class.getClassLoader(),
              new Class<?>[] {Statement.class},
              (proxy, method, args) -> {
                if ("execute".equals(method.getName())
                    && args != null
                    && args.length == 1
                    && args[0] instanceof String sql) {
                  statements.add(sql);
                }
                return method.invoke(real, args);
              });
    }
  }

  private PostgresSlotDriver newDriver(SnapshotStore store) {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("postgresql", INSTANCE_NAME)).thenReturn(handle);
    return new PostgresSlotDriver(
        catalog,
        new InMemoryCredentialGroupStore(),
        properties,
        store,
        h -> jdbc,
        new SimpleMeterRegistry());
  }

  private PostgresSlotDriver newDriverWithJdbc(Function<InstanceHandle, JdbcTemplate> jdbcFactory) {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("postgresql", INSTANCE_NAME)).thenReturn(handle);
    return new PostgresSlotDriver(
        catalog,
        new InMemoryCredentialGroupStore(),
        properties,
        snapshotStore,
        jdbcFactory,
        new SimpleMeterRegistry());
  }

  private void insertInSingleDeferredTxn(String... insertSqls) throws SQLException {
    try (Connection conn = jdbc.getDataSource().getConnection();
        Statement st = conn.createStatement()) {
      conn.setAutoCommit(false);
      st.execute("SET CONSTRAINTS ALL DEFERRED");
      for (String sql : insertSqls) {
        st.executeUpdate(sql);
      }
      conn.commit();
    }
  }

  private void cleanupSchema(String schema) {
    jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
  }

  private Slot newSlot(String id, String resourceName) {
    InstanceDescriptor instance =
        new InstanceDescriptor(
            INSTANCE_NAME,
            "postgresql",
            "18",
            "jdbc:postgresql://ut:5432/kailash",
            null,
            true,
            0L,
            1,
            null);
    return new Slot(
        id,
        "postgresql",
        resourceName,
        null,
        null,
        new SlotCredentials(TEST_SLOT_ROLE, "p", null),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        instance);
  }

  private ShellRequest shell(Slot slot, PgSlotSpec spec) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        PgSpecTranslator.toShellSpec(spec),
        handle);
  }

  private ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        handle);
  }

  private SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new PgConnection("postgresql", "ut", 5432, "kailash", null, null),
        handle);
  }
}
