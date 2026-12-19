/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.pg.PgConnection;
import com.wxcount.kailash.plugin.pg.PgIdentifierValidator;
import com.wxcount.kailash.plugin.pg.PgSeedPayload;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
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
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.NonTransientDataAccessResourceException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
public class PostgresSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "postgresql";

  static final String ROLE_PREFIX = "ku_";

  private final Object lock = new Object();

  private final CredentialGroupStore groupStore;

  private final PgPluginProperties properties;

  private final MeterRegistry meterRegistry;

  private final InstanceCatalog catalog;

  private final ConcurrentMap<String, CredentialGroupRegistry> groupsByInstance =
      new ConcurrentHashMap<>();

  private final PgInstanceConnections connections;

  private final PgSnapshotManager snapshotManager;

  private final SeedConnectionFactory seedConnections;

  @FunctionalInterface
  public interface SeedConnectionFactory {
    Connection connect(SeedRequest req) throws SQLException;
  }

  private static Connection driverManagerSeedConnection(SeedRequest req) throws SQLException {
    PgConnection connection = (PgConnection) req.connection();
    return DriverManager.getConnection(
        connection.deriveUrls(null).get("jdbc"),
        req.slotCredentials().username(),
        req.slotCredentials().password());
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      MeterRegistry meterRegistry) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        PgInstanceConnections::adminJdbcTemplate,
        PgInstanceConnections::probeJdbcTemplate,
        PostgresSlotDriver::driverManagerSeedConnection,
        PgSnapshotManager.defaultSchemaDdlSource(properties),
        meterRegistry);
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      MeterRegistry meterRegistry) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        PostgresSlotDriver::driverManagerSeedConnection,
        PgSnapshotManager.defaultSchemaDdlSource(properties),
        meterRegistry);
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections,
      MeterRegistry meterRegistry) {
    this(
        catalog,
        groupStore,
        properties,
        snapshotStore,
        jdbcFactory,
        jdbcFactory,
        seedConnections,
        PgSnapshotManager.defaultSchemaDdlSource(properties),
        meterRegistry);
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections,
      SchemaDdlSource schemaDdlSource,
      MeterRegistry meterRegistry) {
    this.catalog = catalog;
    this.groupStore = groupStore;
    this.properties = properties;
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry");
    this.connections = new PgInstanceConnections(jdbcFactory, jdbcFactory);
    this.snapshotManager = new PgSnapshotManager(connections, snapshotStore, schemaDdlSource);
    this.seedConnections = seedConnections;
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupStore groupStore,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory,
      SeedConnectionFactory seedConnections,
      SchemaDdlSource schemaDdlSource,
      MeterRegistry meterRegistry) {
    this.catalog = catalog;
    this.groupStore = groupStore;
    this.properties = properties;
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry");
    this.connections = new PgInstanceConnections(jdbcFactory, probeJdbcFactory);
    this.snapshotManager = new PgSnapshotManager(connections, snapshotStore, schemaDdlSource);
    this.seedConnections = seedConnections;
  }

  private <T> T timeDriverPhase(String operation, String phase, Supplier<T> action) {
    long startNanos = System.nanoTime();
    String outcome = "failure";
    try {
      T result = action.get();
      outcome = "success";
      return result;
    } finally {
      Timer.builder("kailash.postgresql.driver")
          .tag("operation", operation)
          .tag("phase", phase)
          .tag("outcome", outcome)
          .register(meterRegistry)
          .record(
              TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos), TimeUnit.MILLISECONDS);
    }
  }

  private void timeDriverPhase(String operation, String phase, Runnable action) {
    timeDriverPhase(
        operation,
        phase,
        () -> {
          action.run();
          return null;
        });
  }

  @Override
  public String categoryId() {
    return CATEGORY_ID;
  }

  @Override
  public int maxCapacity() {
    return properties.getMaxCapacity();
  }

  @Override
  public List<String> supportedVersions() {
    return List.of("18");
  }

  @Override
  public boolean requiresInstances() {
    return true;
  }

  @Override
  public boolean requiresAdminCredentials() {
    return true;
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    try {
      JdbcTemplate jdbc = connections.forProbe(instance);
      jdbc.queryForObject("SELECT 1", Integer.class);
      return InstanceHealth.up("SELECT 1 ok", collectGauges(instance, jdbc));
    } catch (DataAccessException e) {
      log.warn(
          "[pg-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("SELECT 1 failed: " + e.getMessage());
    }
  }

  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
  private Map<String, Long> collectGauges(InstanceHandle instance, JdbcTemplate jdbc) {
    try {
      Long connections = jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity", Long.class);
      String limit = jdbc.queryForObject("SHOW max_connections", String.class);

      if (connections == null || limit == null) {
        log.warn(
            "[pg-driver] gauge collection failed: instance={}, reason=null gauge row (SQL NULL"
                + " from a single-column query)",
            instance.name());
        return null;
      }
      return Map.of("connections", connections, "connections_limit", Long.parseLong(limit));
    } catch (DataAccessException | NumberFormatException e) {
      log.warn(
          "[pg-driver] gauge collection failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return null;
    }
  }

  private JdbcTemplate probeJdbc(Slot slot) {
    InstanceDescriptor instance = slot.instance();
    if (instance == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return connections.forInstance(catalog.require(CATEGORY_ID, instance.name()));
  }

  private CredentialGroupRegistry groupsFor(InstanceHandle instance) {
    String instanceName = instance.name();
    return groupsByInstance.computeIfAbsent(
        instanceName, k -> new CredentialGroupRegistry(CATEGORY_ID, k, groupStore));
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    if (Boolean.FALSE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "postgresql driver does not support precreateResource=false (acquire always creates an empty schema resource)");
    }

    String suffix =
        spec.suffix() == null ? null : PgIdentifierValidator.validate(spec.suffix(), "suffix");
    JdbcTemplate jdbc = connections.forInstance(PgInstanceConnections.requireShellInstance(req));
    CredentialGroupRegistry groups = groupsFor(req.instance());

    synchronized (lock) {

      String schema =
          timeDriverPhase(
              "acquire",
              "schema",
              () ->
                  SlotNameDeriver.derive(
                          req.slotId(), suffix, c -> schemaExistsByCandidate(jdbc, c))
                      .replace('-', '_'));
      PgIdentifierValidator.validate(schema, "schema");

      String tenantId = req.tenantId();
      CredentialGroupRegistry.GroupMembership membership =
          timeDriverPhase(
              "acquire",
              "credentials",
              () ->
                  groups.joinGroup(
                      spec.requestedCredentials(),
                      () -> {

                        String probe =
                            SlotNameDeriver.derive(
                                req.slotId(), null, c -> roleExistsByCandidate(jdbc, c));
                        return new SlotCredentials(
                            ROLE_PREFIX + SlotNameDeriver.hexOf(probe),
                            UUID.randomUUID().toString().replace("-", ""),
                            null);
                      },
                      tenantId));
      boolean newGroup = membership.newGroup();

      PgInstanceAddress address;
      try {
        address = PgInstanceAddress.parse(req.instance().endpoint());
      } catch (BadRequestException endpointReject) {
        if (newGroup) {
          groups.abandonGroup(membership.username(), tenantId);
        }
        throw endpointReject;
      }

      if (newGroup
          && spec.requestedCredentials() != null
          && roleAccountExists(jdbc, spec.requestedCredentials().username())) {

        groups.abandonGroup(membership.username(), tenantId);
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "requestedCredentials.username already exists on the instance (foreign or infrastructure"
                + " account): "
                + spec.requestedCredentials().username());
      }
      try {
        timeDriverPhase(
            "acquire",
            "schema",
            () -> {
              jdbc.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
              jdbc.execute("CREATE SCHEMA \"" + schema + "\"");
            });

        if (!properties.getExtensions().isEmpty()) {
          timeDriverPhase(
              "acquire",
              "extensions",
              () -> {
                for (String ext : properties.getExtensions()) {
                  jdbc.execute(
                      "CREATE EXTENSION IF NOT EXISTS "
                          + extensionLiteral(ext)
                          + " WITH SCHEMA public");
                }
              });
        }
        if (newGroup) {
          timeDriverPhase(
              "acquire",
              "credentials",
              () -> {

                jdbc.execute(
                    "CREATE ROLE "
                        + roleLiteral(membership.username())
                        + " LOGIN PASSWORD "
                        + passwordLiteral(membership.password()));

                jdbc.execute(
                    "GRANT "
                        + roleLiteral(membership.username())
                        + " TO CURRENT_USER WITH SET TRUE");
              });
        }
        timeDriverPhase(
            "acquire",
            "privileges",
            () -> {

              jdbc.execute(
                  "GRANT USAGE, CREATE ON SCHEMA \""
                      + schema
                      + "\" TO "
                      + roleLiteral(membership.username()));

              if (Boolean.TRUE.equals(spec.createSchemaPrivilege())) {
                jdbc.execute(
                    "GRANT CREATE ON DATABASE "
                        + roleLiteral(currentDatabase(jdbc))
                        + " TO "
                        + roleLiteral(membership.username()));

                Boolean granted =
                    jdbc.queryForObject(
                        "SELECT has_database_privilege(?, current_database(), 'CREATE')",
                        Boolean.class,
                        membership.username());
                if (!Boolean.TRUE.equals(granted)) {
                  throw schemaGrantNotEffective(membership.username());
                }
              }

              jdbc.execute(
                  "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                      + schema
                      + "\" GRANT ALL ON TABLES TO "
                      + roleLiteral(membership.username()));
              jdbc.execute(
                  "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                      + schema
                      + "\" GRANT ALL ON SEQUENCES TO "
                      + roleLiteral(membership.username()));
            });
      } catch (DataAccessException e) {
        rollbackAcquire(jdbc, groups, schema, membership, tenantId, e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
      timeDriverPhase(
          "acquire", "credentials", () -> groups.confirmJoin(membership.username(), tenantId));
      log.info(
          "[pg-driver] acquire ok: slotId={}, instance={}, role={}, schema={}",
          req.slotId(),
          req.instance().name(),
          membership.username(),
          schema);

      PgConnection connection =
          new PgConnection(
              "postgresql",
              address.host(),
              address.port(),
              address.database(),
              schema + ",public",
              address.parameters());
      return new AcquireResult(
          new SlotCredentials(membership.username(), membership.password(), null),
          schema,
          connection);
    }
  }

  @Override
  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Schema name is validated by PgIdentifierValidator; seedSql is arbitrary client SQL and must be executed by statement.execute")
  public void provision(SeedRequest req, SeedPayload payload) {
    if (payload == null) {
      return;
    }
    if (!(payload instanceof PgSeedPayload pgSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be PgSeedPayload for postgresql, got: " + payload.getClass().getName());
    }
    List<String> sqls = pgSeed.seedSql();
    if (sqls.isEmpty()) {
      return;
    }
    String schema = PgIdentifierValidator.validate(req.resourceName(), "resourceName");

    try (Connection conn = seedConnections.connect(req);
        Statement stmt = conn.createStatement()) {

      stmt.execute("SET search_path TO \"" + schema + "\", public");
      for (String sql : sqls) {
        stmt.execute(sql);
      }
      log.info(
          "[pg-driver] provision slotId={}, schema={}, seedSqlCount={}, identity=slot",
          req.slotId(),
          schema,
          sqls.size());
    } catch (SQLException e) {
      log.error(
          "[pg-driver] provision failed, slotId={}, schema={}, seedSqlCount={}",
          req.slotId(),
          schema,
          sqls.size(),
          e);

      if ("42501".equals(e.getSQLState())) {
        throw new InternalErrorException(
            SlotErrorCode.PROVISION_FAILED,
            "seedSql executed as the slot role (least privilege); statement denied with 42501"
                + " (permission denied) — admin-level statements such as CREATE EXTENSION go through"
                + " the deployment-side KAILASH_PLUGIN_PG_EXTENSIONS preinstall list; cause: "
                + e.getMessage(),
            e);
      }
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public void deprovision(ShellRequest req) {
    String schema = PgIdentifierValidator.validate(req.resourceName(), "resourceName");
    String username = requireSlotUsername(req);
    JdbcTemplate jdbc = connections.forInstance(PgInstanceConnections.requireShellInstance(req));
    CredentialGroupRegistry groups = groupsFor(req.instance());
    try {
      timeDriverPhase(
          "deprovision",
          "schema",
          () -> jdbc.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE"));
    } catch (DataAccessException e) {
      log.error("[pg-driver] deprovision failed, slotId={}, schema={}", req.slotId(), schema, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }

    synchronized (lock) {
      boolean groupEmpty;
      try {
        groupEmpty =
            timeDriverPhase(
                "deprovision", "credentials", () -> groups.leaveGroup(username, req.tenantId()));
      } catch (SystemException groupMissing) {

        log.info(
            "[pg-driver] deprovision group-row-missing recovery: group {} not in store (e.g. meta DB rebuilt while broker role remains), idempotent DROP ROLE IF EXISTS",
            username);
        try {
          timeDriverPhase("deprovision", "credentials", () -> dropRoleIdempotently(jdbc, username));
        } catch (DataAccessException e) {
          log.error(
              "[pg-driver] deprovision group-row-missing recovery DROP ROLE failed (orphan role may remain, manual cleanup needed): role={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
        log.info(
            "[pg-driver] deprovision ok (group-row-missing recovery path): slotId={}, role={}, schema={}",
            req.slotId(),
            username,
            schema);
        return;
      }
      if (groupEmpty) {
        try {

          timeDriverPhase("deprovision", "credentials", () -> dropRoleIdempotently(jdbc, username));
        } catch (DataAccessException e) {

          log.error(
              "[pg-driver] deprovision DROP ROLE failed (orphan role may remain, manual cleanup needed): role={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
      }
    }
    log.info(
        "[pg-driver] deprovision ok: slotId={}, role={}, schema={}",
        req.slotId(),
        username,
        schema);
  }

  @Override
  public String snapshot(ShellRequest req) {
    return snapshotManager.snapshot(req);
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {

  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    snapshotManager.restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    snapshotManager.restoreCrossNamespace(req, snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {

  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return PgProbe.health(probeJdbc(slot), slot);
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return PgProbe.logs(req.slotId(), page, size, query);
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    return PgProbe.stats(probeJdbc(slot), slot);
  }

  private static String currentDatabase(JdbcTemplate jdbc) {
    return Objects.requireNonNull(
        jdbc.queryForObject("SELECT current_database()", String.class),
        "SELECT current_database() returned null");
  }

  private static boolean schemaExistsByCandidate(JdbcTemplate jdbc, String candidateFullName) {
    String schema = candidateFullName.replace('-', '_');
    return !jdbc.queryForList(
            "SELECT schema_name FROM information_schema.schemata WHERE schema_name = ?",
            String.class,
            schema)
        .isEmpty();
  }

  private static boolean roleExistsByCandidate(JdbcTemplate jdbc, String candidateFullName) {
    String role = ROLE_PREFIX + SlotNameDeriver.hexOf(candidateFullName);
    return !jdbc.queryForList("SELECT rolname FROM pg_roles WHERE rolname = ?", String.class, role)
        .isEmpty();
  }

  private static boolean roleAccountExists(JdbcTemplate jdbc, String username) {
    return !jdbc.queryForList(
            "SELECT rolname FROM pg_roles WHERE rolname = ?", String.class, username)
        .isEmpty();
  }

  private static void dropRoleIdempotently(JdbcTemplate jdbc, String username) {
    boolean roleExists =
        !jdbc.queryForList("SELECT rolname FROM pg_roles WHERE rolname = ?", String.class, username)
            .isEmpty();
    if (roleExists) {
      jdbc.execute(
          "REVOKE ALL PRIVILEGES ON DATABASE "
              + roleLiteral(currentDatabase(jdbc))
              + " FROM "
              + roleLiteral(username));

      jdbc.execute(
          (ConnectionCallback<Void>)
              connection -> {
                try (Statement statement = connection.createStatement()) {
                  statement.execute(
                      "GRANT " + roleLiteral(username) + " TO CURRENT_USER WITH SET TRUE");
                  try {
                    statement.execute("SET ROLE " + roleLiteral(username));
                    statement.execute("DROP OWNED BY " + roleLiteral(username) + " CASCADE");
                  } finally {
                    statement.execute("RESET ROLE");
                  }
                }
                return null;
              });
    }
    jdbc.execute("DROP ROLE IF EXISTS " + roleLiteral(username));
  }

  private static String requireSlotUsername(ShellRequest req) {
    if (req.slotUsername() == null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "postgresql deprovision cannot locate credential group: slotId="
              + req.slotId()
              + " has no slot username (engine should write credentials back to slot after acquire"
              + " succeeds, so deprovision works after restart)");
    }
    return req.slotUsername();
  }

  private static String extensionLiteral(String extension) {
    if (extension == null || !extension.matches("^[a-z][a-z0-9_]*$")) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid extension name (PG extension name rule: lowercase letter first, then lowercase letters/digits/underscores): "
              + extension);
    }
    return "\"" + extension + "\"";
  }

  private static String roleLiteral(String username) {
    if (username.length() > 63) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "role name too long (PG identifier <= 63 chars): length=" + username.length());
    }
    return "\"" + username.replace("\"", "\"\"") + "\"";
  }

  private static String passwordLiteral(String password) {
    return "E'" + password.replace("\\", "\\\\").replace("'", "''") + "'";
  }

  private static NonTransientDataAccessResourceException schemaGrantNotEffective(String role) {
    return new NonTransientDataAccessResourceException(
        "createSchemaPrivilege=true but GRANT CREATE ON DATABASE did not take effect"
            + " (instance admin lacks GRANT OPTION on the database — ops account"
            + " script out of sync): role="
            + role);
  }

  private static void rollbackAcquire(
      JdbcTemplate jdbc,
      CredentialGroupRegistry groups,
      String schema,
      CredentialGroupRegistry.GroupMembership membership,
      String tenantId,
      DataAccessException cause) {
    log.error(
        "[pg-driver] acquire failed, rolling back: role={}, schema={}, newGroup={}",
        membership.username(),
        schema,
        membership.newGroup(),
        cause);
    try {
      jdbc.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
    } catch (DataAccessException cleanupFailure) {
      log.error(
          "[pg-driver] acquire rollback delete schema failed (orphan schema may remain, manual cleanup needed): schema={}",
          schema,
          cleanupFailure);
    }
    if (membership.newGroup()) {
      try {

        dropRoleIdempotently(jdbc, membership.username());
      } catch (DataAccessException cleanupFailure) {
        log.error(
            "[pg-driver] acquire rollback delete role failed (orphan role may remain, manual cleanup needed): role={}",
            membership.username(),
            cleanupFailure);
      }
      groups.abandonGroup(membership.username(), tenantId);
    }
  }
}
