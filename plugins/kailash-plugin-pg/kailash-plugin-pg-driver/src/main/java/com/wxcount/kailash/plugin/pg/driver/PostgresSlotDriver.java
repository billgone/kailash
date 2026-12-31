/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.pg.PgConnection;
import com.wxcount.kailash.plugin.pg.PgIdentifierValidator;
import com.wxcount.kailash.plugin.pg.PgSeedPayload;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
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
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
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

  private static final int GROUP_STRIPE_COUNT = 256;
  private static final int DATABASE_STRIPE_COUNT = 64;

  private static final int KAILASH_ADVISORY_NAMESPACE = 0x4B4C;

  private static final int EXTENSION_PREPARE_LOCK_PURPOSE = 1;

  private static final ReentrantLock[] GROUP_LOCKS = new ReentrantLock[GROUP_STRIPE_COUNT];
  private static final ReentrantLock[] DATABASE_LOCKS = new ReentrantLock[DATABASE_STRIPE_COUNT];

  static {
    for (int i = 0; i < GROUP_STRIPE_COUNT; i++) {
      GROUP_LOCKS[i] = new ReentrantLock();
    }
    for (int i = 0; i < DATABASE_STRIPE_COUNT; i++) {
      DATABASE_LOCKS[i] = new ReentrantLock();
    }
  }

  private static ReentrantLock groupLockFor(
      InstanceHandle instance, String tenantId, String username) {
    String key = instance.name() + '\0' + (tenantId == null ? "" : tenantId) + '\0' + username;
    return GROUP_LOCKS[Math.floorMod(key.hashCode(), GROUP_STRIPE_COUNT)];
  }

  private static ReentrantLock databaseLockFor(InstanceHandle instance) {
    return DATABASE_LOCKS[Math.floorMod(instance.name().hashCode(), DATABASE_STRIPE_COUNT)];
  }

  private static String sqlStateOf(DataAccessException e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SQLException sqlEx && sqlEx.getSQLState() != null) {
        return sqlEx.getSQLState();
      }
    }
    return null;
  }

  private final CredentialGroupMembership groupMembership;

  private final PgPluginProperties properties;

  private final MeterRegistry meterRegistry;

  private final InstanceCatalog catalog;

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
      CredentialGroupMembership groupMembership,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      MeterRegistry meterRegistry) {
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        instance -> PgInstanceConnections.adminJdbcTemplate(instance, properties.getPoolSize()),
        PgInstanceConnections::probeJdbcTemplate,
        PostgresSlotDriver::driverManagerSeedConnection,
        PgSnapshotManager.defaultSchemaDdlSource(properties),
        meterRegistry);
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      MeterRegistry meterRegistry) {
    this(
        catalog,
        groupMembership,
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
      CredentialGroupMembership groupMembership,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections,
      MeterRegistry meterRegistry) {
    this(
        catalog,
        groupMembership,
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
      CredentialGroupMembership groupMembership,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      SeedConnectionFactory seedConnections,
      SchemaDdlSource schemaDdlSource,
      MeterRegistry meterRegistry) {
    this.catalog = catalog;
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
    this.properties = properties;
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry");
    this.connections = new PgInstanceConnections(jdbcFactory, jdbcFactory);
    this.snapshotManager =
        new PgSnapshotManager(connections, snapshotStore, schemaDdlSource, seedConnections);
    this.seedConnections = seedConnections;
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory,
      SeedConnectionFactory seedConnections,
      SchemaDdlSource schemaDdlSource,
      MeterRegistry meterRegistry) {
    this.catalog = catalog;
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
    this.properties = properties;
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry");
    this.connections = new PgInstanceConnections(jdbcFactory, probeJdbcFactory);
    this.snapshotManager =
        new PgSnapshotManager(connections, snapshotStore, schemaDdlSource, seedConnections);
    this.seedConnections = seedConnections;
  }

  private <T> T timeDriverPhase(String operation, String phase, Supplier<T> action) {
    return timeDriverPhase(operation, phase, action, true);
  }

  private <T> T timeDriverPhase(
      String operation, String phase, Supplier<T> action, boolean timerFailureFatal) {
    long startNanos = System.nanoTime();
    String outcome = "failure";
    RuntimeException actionFailure = null;
    try {
      T result = action.get();
      outcome = "success";
      return result;
    } catch (RuntimeException e) {
      actionFailure = e;
      throw e;
    } finally {
      recordDriverPhase(operation, phase, outcome, startNanos, actionFailure, timerFailureFatal);
    }
  }

  private void recordDriverPhase(
      String operation,
      String phase,
      String outcome,
      long startNanos,
      RuntimeException actionFailure,
      boolean timerFailureFatal) {
    try {
      Timer.builder("kailash.postgresql.driver")
          .tag("operation", operation)
          .tag("phase", phase)
          .tag("outcome", outcome)
          .register(meterRegistry)
          .record(
              TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos), TimeUnit.MILLISECONDS);
    } catch (RuntimeException timerFailure) {
      if (actionFailure != null) {

        suppressSecondary(actionFailure, timerFailure);
      } else if (timerFailureFatal) {

        throw timerFailure;
      } else {

        log.error(
            "[pg-driver] phase timer failed after successful action, continuing: operation={}, phase={}",
            operation,
            phase,
            timerFailure);
      }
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

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  @Override
  public void prepareInstance(InstanceHandle instance) {
    List<String> extensions = properties.getExtensions();
    if (extensions.isEmpty()) {
      log.info(
          "[pg-driver] instance preparation skipped (empty extension list): instance={}",
          instance.name());
      return;
    }
    for (String ext : extensions) {
      extensionLiteral(ext);
    }
    JdbcTemplate jdbc = connections.forInstance(instance);
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT name, (installed_version IS NOT NULL) AS installed"
                + " FROM pg_available_extensions"
                + " WHERE name = ANY (string_to_array(?, ','))",
            String.join(",", extensions));
    Map<String, Boolean> installed = new LinkedHashMap<>();
    for (Map<String, Object> row : rows) {
      installed.put(String.valueOf(row.get("name")), Boolean.TRUE.equals(row.get("installed")));
    }
    for (String ext : extensions) {
      if (!installed.containsKey(ext)) {
        throw extensionNotAvailable(instance, ext);
      }
    }
    if (extensions.stream().allMatch(installed::get)) {
      log.info(
          "[pg-driver] instance prepared (all {} extension(s) already installed): instance={}",
          extensions.size(),
          instance.name());
      return;
    }
    long startNanos = System.nanoTime();
    List<String> newlyInstalled =
        jdbc.execute(
            (ConnectionCallback<List<String>>)
                conn -> {
                  List<String> created = new ArrayList<>();
                  String currentExt = null;
                  try {
                    conn.setAutoCommit(false);
                    try (Statement st = conn.createStatement()) {

                      st.execute(
                          "SELECT pg_advisory_xact_lock("
                              + KAILASH_ADVISORY_NAMESPACE
                              + ", "
                              + EXTENSION_PREPARE_LOCK_PURPOSE
                              + ")");
                      Map<String, Boolean> lockedView = queryInstalled(conn, extensions);

                      for (String ext : extensions) {
                        if (!lockedView.containsKey(ext)) {
                          throw extensionNotAvailable(instance, ext);
                        }
                      }
                      for (String ext : extensions) {
                        if (lockedView.get(ext)) {
                          continue;
                        }
                        currentExt = ext;
                        st.execute(
                            "CREATE EXTENSION IF NOT EXISTS "
                                + extensionLiteral(ext)
                                + " WITH SCHEMA public");
                        created.add(ext);
                      }
                    }
                    conn.commit();
                    return created;
                  } catch (SQLException | RuntimeException e) {
                    rollbackQuietly(conn);
                    if (currentExt != null) {

                      throw new InternalErrorException(
                          SystemErrorCode.CONFIGURATION_ERROR,
                          "instance "
                              + instance.name()
                              + " failed to install extension \""
                              + currentExt
                              + "\": "
                              + e.getMessage()
                              + " (admin account lacks privilege? extension not trusted? fix the instance or"
                              + " kailash.plugin.pg.extensions)",
                          e);
                    }
                    throw e;
                  } finally {
                    restoreAutoCommit(conn);
                  }
                });
    log.info(
        "[pg-driver] instance prepared: instance={}, extensions={}, newlyInstalled={}, took={}ms",
        instance.name(),
        extensions,
        newlyInstalled,
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
  }

  private static BadRequestException extensionNotAvailable(InstanceHandle instance, String ext) {
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "instance "
            + instance.name()
            + " does not provide extension \""
            + ext
            + "\" (not in pg_available_extensions) — fix kailash.plugin.pg.extensions or"
            + " install the extension's .control file on the instance");
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, Boolean> queryInstalled(Connection conn, List<String> extensions)
      throws SQLException {
    Map<String, Boolean> installed = new LinkedHashMap<>();
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT name, (installed_version IS NOT NULL) AS installed"
                + " FROM pg_available_extensions"
                + " WHERE name = ANY (string_to_array(?, ','))")) {
      ps.setString(1, String.join(",", extensions));
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          installed.put(rs.getString("name"), rs.getBoolean("installed"));
        }
      }
    }
    return installed;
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

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    if (Boolean.FALSE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "postgresql driver does not support precreateResource=false (acquire always creates an empty schema resource)");
    }

    if (spec.requestedCredentials() != null && spec.requestedCredentials().username() != null) {
      validateRoleNameLength(spec.requestedCredentials().username());
    }

    String suffix =
        spec.suffix() == null ? null : PgIdentifierValidator.validate(spec.suffix(), "suffix");
    JdbcTemplate jdbc = connections.forInstance(PgInstanceConnections.requireShellInstance(req));

    String tenantId = req.tenantId();
    boolean requestedCreds = spec.requestedCredentials() != null;
    ReentrantLock groupLock =
        requestedCreds
            ? groupLockFor(req.instance(), tenantId, spec.requestedCredentials().username())
            : null;
    if (groupLock != null) {
      groupLock.lock();
    }
    try {

      Set<String> triedCandidates = new HashSet<>();
      String schema =
          timeDriverPhase(
              "acquire",
              "schema",
              () ->
                  SlotNameDeriver.derive(req.slotId(), suffix, triedCandidates::contains)
                      .replace('-', '_'));
      PgIdentifierValidator.validate(schema, "schema");

      AtomicReference<GroupMembership> membershipRef = new AtomicReference<>();
      try {
        timeDriverPhase(
            "acquire",
            "credentials",
            () -> {
              GroupMembership joined = joinGroup(req, jdbc);
              membershipRef.set(joined);
              return joined;
            });
      } catch (RuntimeException e) {
        GroupMembership joined = membershipRef.get();
        if (joined != null) {
          leaveGroupAfterFailure(req, joined, !joined.createAccount(), e);
        }
        throw e;
      }
      GroupMembership membership = membershipRef.get();
      boolean newGroup = membership.createAccount();

      PgInstanceAddress address;
      try {
        address = PgInstanceAddress.parse(req.instance().endpoint());

        if (newGroup
            && spec.requestedCredentials() != null
            && roleAccountExists(jdbc, spec.requestedCredentials().username())) {
          throw new BadRequestException(
              SlotErrorCode.SPEC_FIELD_INVALID,
              "requestedCredentials.username already exists on the instance (foreign or infrastructure"
                  + " account): "
                  + spec.requestedCredentials().username());
        }
      } catch (RuntimeException e) {
        leaveGroupAfterFailure(req, membership, !newGroup, e);
        throw e;
      }

      boolean csp = Boolean.TRUE.equals(spec.createSchemaPrivilege());

      AcquireProgress progress = new AcquireProgress();
      progress.schema = schema;
      try {
        timeDriverPhase(
            "acquire",
            "schema",
            () -> {
              ReentrantLock databaseLock = csp ? databaseLockFor(req.instance()) : null;

              boolean claimed = false;
              while (!claimed) {
                String hyphenCandidate =
                    SlotNameDeriver.derive(req.slotId(), suffix, triedCandidates::contains);
                String candidate = hyphenCandidate.replace('-', '_');
                PgIdentifierValidator.validate(candidate, "schema");
                progress.schema = candidate;
                List<String> ddl = new ArrayList<>();
                ddl.add("CREATE SCHEMA \"" + candidate + "\"");
                if (newGroup) {

                  ddl.add(
                      "CREATE ROLE "
                          + roleLiteral(membership.username())
                          + " LOGIN PASSWORD "
                          + passwordLiteral(membership.password()));

                  ddl.add(
                      "GRANT "
                          + roleLiteral(membership.username())
                          + " TO CURRENT_USER WITH SET TRUE");
                }

                ddl.add(
                    "GRANT USAGE, CREATE ON SCHEMA \""
                        + candidate
                        + "\" TO "
                        + roleLiteral(membership.username()));
                if (csp) {

                  ddl.add(
                      "GRANT CREATE ON DATABASE \""
                          + currentDatabase(jdbc)
                          + "\" TO "
                          + roleLiteral(membership.username()));
                }

                ddl.add(
                    "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                        + candidate
                        + "\" GRANT ALL ON TABLES TO "
                        + roleLiteral(membership.username()));
                ddl.add(
                    "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
                        + candidate
                        + "\" GRANT ALL ON SEQUENCES TO "
                        + roleLiteral(membership.username()));
                if (databaseLock != null) {
                  databaseLock.lock();
                }
                try {
                  jdbc.execute(
                      (ConnectionCallback<Void>)
                          conn -> {
                            try {
                              conn.setAutoCommit(false);
                              try (Statement st = conn.createStatement()) {

                                st.execute(String.join(";\n", ddl));

                                progress.schemaCreated = true;
                                if (newGroup) {
                                  progress.roleCreated = true;
                                }
                                if (csp) {

                                  verifyDatabaseCreatePrivilege(conn, membership.username());
                                }
                              }
                              conn.commit();
                              return null;
                            } catch (SQLException | RuntimeException e) {
                              rollbackQuietly(conn);
                              throw e;
                            } finally {
                              restoreAutoCommit(conn);
                            }
                          });
                } catch (DataAccessException e) {
                  if ("42P06".equals(sqlStateOf(e))) {
                    triedCandidates.add(hyphenCandidate);
                    continue;
                  }
                  throw e;
                } finally {
                  if (databaseLock != null) {
                    databaseLock.unlock();
                  }
                }
                claimed = true;
              }
            });
      } catch (DataAccessException e) {
        rollbackAcquire(jdbc, progress, membership, req, e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      } catch (RuntimeException e) {

        rollbackAcquire(jdbc, progress, membership, req, e);
        throw e;
      }

      try {
        timeDriverPhase(
            "acquire",
            "credentials",
            () -> {
              if (membership.shared() && membership.createAccount()) {
                groupMembership.confirm(
                    req.credentialGroupId(), req.slotId(), membership.password(), null);
              }
            });
        log.info(
            "[pg-driver] acquire ok: slotId={}, instance={}, role={}, schema={}",
            req.slotId(),
            req.instance().name(),
            membership.username(),
            progress.schema);
        PgConnection connection =
            new PgConnection(
                "postgresql",
                address.host(),
                address.port(),
                address.database(),
                progress.schema + ",public",
                address.parameters());
        return new AcquireResult(
            new SlotCredentials(membership.username(), membership.password(), null),
            progress.schema,
            connection);
      } catch (RuntimeException e) {
        rollbackAcquire(jdbc, progress, membership, req, e);
        throw e;
      }
    } finally {
      if (groupLock != null) {
        groupLock.unlock();
      }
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
                + " the KAILASH_PLUGIN_PG_EXTENSIONS preinstall list, installed once at agent"
                + " startup (changing the list requires an agent restart); cause: "
                + e.getMessage(),
            e);
      }
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public void deprovision(ShellRequest req) {
    String resourceName = req.resourceName();
    String slotId = req.slotId();

    if (slotId != null
        && !slotId.isEmpty()
        && PgSlotSpec.pendingResourceName(slotId).equals(resourceName)) {
      if (req.credentialGroupId() != null) {
        groupMembership.leave(req.credentialGroupId(), slotId, false);
      } else {
        log.info(
            "[pg-driver] deprovision skipped: request carries only the acquire placeholder; no addressable resource in this request, slotId={}, resourceName={}",
            slotId,
            resourceName);
      }
      return;
    }
    String schema = PgIdentifierValidator.validate(resourceName, "resourceName");
    String username = requireSlotUsername(req);
    JdbcTemplate jdbc = connections.forInstance(PgInstanceConnections.requireShellInstance(req));
    try {
      timeDriverPhase(
          "deprovision",
          "schema",
          () -> jdbc.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE"));
    } catch (DataAccessException e) {
      log.error("[pg-driver] deprovision failed, slotId={}, schema={}", req.slotId(), schema, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }

    ReentrantLock groupLock = groupLockFor(req.instance(), req.tenantId(), username);
    groupLock.lock();
    try {
      boolean groupEmpty;
      try {
        CredentialGroupLeaveResult result =
            timeDriverPhase(
                "deprovision",
                "credentials",
                () ->
                    req.credentialGroupId() == null
                        ? new CredentialGroupLeaveResult(true, List.of())
                        : groupMembership.leave(req.credentialGroupId(), req.slotId(), true),
                false);
        groupEmpty = result.last();
      } catch (NotFoundException groupMissing) {

        log.info(
            "[pg-driver] deprovision group-row-missing recovery: role={}, idempotent DROP ROLE IF EXISTS",
            username);
        try {
          timeDriverPhase(
              "deprovision",
              "credentials",
              () -> dropRoleIdempotently(jdbc, username, req.instance()));
        } catch (DataAccessException e) {
          log.error(
              "[pg-driver] deprovision group-row-missing recovery DROP ROLE failed: role={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
        return;
      }
      if (groupEmpty) {
        try {

          timeDriverPhase(
              "deprovision",
              "credentials",
              () -> dropRoleIdempotently(jdbc, username, req.instance()));
        } catch (DataAccessException e) {

          log.error(
              "[pg-driver] deprovision DROP ROLE failed (orphan role may remain, manual cleanup needed): role={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
      }
    } finally {
      groupLock.unlock();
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
    snapshotManager.restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {

  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {

  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    snapshotManager.restoreCrossNamespace(req, snapshotRef);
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

  private static void verifyDatabaseCreatePrivilege(Connection conn, String role)
      throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT has_database_privilege(?, current_database(), 'CREATE')")) {
      ps.setString(1, role);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next() || !rs.getBoolean(1)) {
          throw schemaGrantNotEffective(role);
        }
      }
    }
  }

  private static void rollbackQuietly(Connection conn) {
    try {
      conn.rollback();
    } catch (SQLException rollbackEx) {
      log.warn("[pg-driver] transaction rollback failed", rollbackEx);
    }
  }

  private static void restoreAutoCommit(Connection conn) {
    try {
      conn.setAutoCommit(true);
    } catch (SQLException resetEx) {
      log.warn("[pg-driver] autoCommit restore failed on pooled connection", resetEx);
    }
  }

  private static boolean roleHoldsDatabasePrivilege(JdbcTemplate jdbc, String username) {
    return !jdbc.queryForList(
            "SELECT 1 FROM pg_database d"
                + " WHERE d.datname = current_database()"
                + " AND EXISTS (SELECT 1 FROM aclexplode(coalesce(d.datacl, acldefault('d', d.datdba))) a"
                + " WHERE a.grantee = (SELECT oid FROM pg_roles WHERE rolname = ?))",
            String.class,
            username)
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

  private static void dropRoleIdempotently(
      JdbcTemplate jdbc, String username, InstanceHandle instance) {
    boolean roleExists =
        !jdbc.queryForList("SELECT rolname FROM pg_roles WHERE rolname = ?", String.class, username)
            .isEmpty();
    if (!roleExists) {
      jdbc.execute("DROP ROLE IF EXISTS " + roleLiteral(username));
      return;
    }

    boolean holdsDatabasePrivilege = roleHoldsDatabasePrivilege(jdbc, username);
    String database = holdsDatabasePrivilege ? currentDatabase(jdbc) : null;

    ReentrantLock databaseLock = holdsDatabasePrivilege ? databaseLockFor(instance) : null;
    if (databaseLock != null) {
      databaseLock.lock();
    }
    try {
      jdbc.execute(
          (ConnectionCallback<Void>)
              connection -> {
                try {
                  connection.setAutoCommit(false);
                  try (Statement statement = connection.createStatement()) {
                    if (holdsDatabasePrivilege) {
                      statement.execute(
                          "REVOKE ALL PRIVILEGES ON DATABASE \""
                              + database
                              + "\" FROM "
                              + roleLiteral(username));
                    }

                    statement.execute(
                        "GRANT " + roleLiteral(username) + " TO CURRENT_USER WITH SET TRUE");
                    statement.execute("SET ROLE " + roleLiteral(username));
                    statement.execute("DROP OWNED BY " + roleLiteral(username) + " CASCADE");
                    statement.execute("RESET ROLE");
                    statement.execute("DROP ROLE IF EXISTS " + roleLiteral(username));
                  }
                  connection.commit();
                  return null;
                } catch (SQLException | RuntimeException e) {
                  rollbackQuietly(connection);
                  throw e;
                } finally {
                  restoreAutoCommit(connection);
                }
              });
    } finally {
      if (databaseLock != null) {
        databaseLock.unlock();
      }
    }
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
    validateRoleNameLength(username);
    return "\"" + username.replace("\"", "\"\"") + "\"";
  }

  private static void validateRoleNameLength(String username) {
    int utf8Length = username.getBytes(StandardCharsets.UTF_8).length;
    if (utf8Length > 63) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "role name too long (PG identifier <= 63 UTF-8 bytes): utf8Length=" + utf8Length);
    }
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

  private record GroupMembership(
      boolean createAccount, String username, String password, boolean shared) {}

  private GroupMembership joinGroup(ShellRequest req, JdbcTemplate jdbc) {
    SlotCredentials requested = req.spec().requestedCredentials();
    if (req.credentialGroupId() == null) {
      SlotCredentials credentials =
          requested != null
              ? requested
              : new SlotCredentials(
                  ROLE_PREFIX
                      + SlotNameDeriver.hexOf(
                          SlotNameDeriver.derive(
                              req.slotId(), null, c -> roleExistsByCandidate(jdbc, c))),
                  UUID.randomUUID().toString().replace("-", ""),
                  null);
      return new GroupMembership(true, credentials.username(), credentials.password(), false);
    }
    CredentialGroupJoinResult result =
        groupMembership.join(
            req.credentialGroupId(),
            req.slotId(),
            requested == null
                ? UUID.randomUUID().toString().replace("-", "")
                : requested.password());
    if (result.decision() == CredentialGroupJoinDecision.IN_PROGRESS) {
      throw new CredentialGroupInProgressException(req.credentialGroupId(), req.slotId());
    }
    return new GroupMembership(
        result.decision() == CredentialGroupJoinDecision.CREATE,
        result.username(),
        result.password(),
        true);
  }

  private static final class AcquireProgress {

    private String schema;

    private boolean schemaCreated;

    private boolean roleCreated;
  }

  private void rollbackAcquire(
      JdbcTemplate jdbc,
      AcquireProgress progress,
      GroupMembership membership,
      ShellRequest req,
      RuntimeException cause) {
    boolean accountCreated = progress.roleCreated || !membership.createAccount();
    if (progress.schemaCreated || progress.roleCreated || membership.shared()) {
      log.error(
          "[pg-driver] acquire failed, rolling back: role={}, schema={}, createAccount={}, schemaCreated={}, roleCreated={}",
          membership.username(),
          progress.schema,
          membership.createAccount(),
          progress.schemaCreated,
          progress.roleCreated,
          cause);
    } else if (log.isDebugEnabled()) {
      log.debug(
          "[pg-driver] acquire failed with nothing to roll back (derived group, schema never"
              + " created): role={}, schema={}",
          membership.username(),
          progress.schema,
          cause);
    }
    if (progress.schemaCreated) {
      try {
        jdbc.execute("DROP SCHEMA IF EXISTS \"" + progress.schema + "\" CASCADE");
      } catch (RuntimeException cleanupFailure) {
        log.error(
            "[pg-driver] acquire rollback delete schema failed (orphan schema may remain, manual cleanup needed): schema={}",
            progress.schema,
            cleanupFailure);
        suppressSecondary(cause, cleanupFailure);
      }
    }
    if (!membership.shared()) {
      if (progress.roleCreated) {
        dropRoleAfterRollback(jdbc, membership.username(), req.instance(), cause);
      }
      return;
    }
    boolean last;
    try {
      last = groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated).last();
    } catch (NotFoundException missingGroup) {
      last = true;
    } catch (RuntimeException leaveFailure) {
      log.error(
          "[pg-driver] acquire rollback leave failed (slot count may remain elevated, manual cleanup needed): slotId={}, credentialGroupId={}",
          req.slotId(),
          req.credentialGroupId(),
          leaveFailure);
      suppressSecondary(cause, leaveFailure);
      return;
    }
    if (last && accountCreated) {
      dropRoleAfterRollback(jdbc, membership.username(), req.instance(), cause);
    }
  }

  private void leaveGroupAfterFailure(
      ShellRequest req,
      GroupMembership membership,
      boolean accountCreated,
      RuntimeException cause) {
    if (!membership.shared()) {
      return;
    }
    try {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated);
    } catch (RuntimeException cleanupFailure) {
      log.error(
          "[pg-driver] acquire leave after failure failed: slotId={}, credentialGroupId={}",
          req.slotId(),
          req.credentialGroupId(),
          cleanupFailure);
      suppressSecondary(cause, cleanupFailure);
    }
  }

  private static void dropRoleAfterRollback(
      JdbcTemplate jdbc, String role, InstanceHandle instance, RuntimeException cause) {
    try {
      dropRoleIdempotently(jdbc, role, instance);
    } catch (RuntimeException cleanupFailure) {
      log.error(
          "[pg-driver] acquire rollback delete role failed (orphan role may remain, manual cleanup needed): role={}",
          role,
          cleanupFailure);
      suppressSecondary(cause, cleanupFailure);
    }
  }

  @SuppressWarnings("PMD.CompareObjectsWithEquals")
  private static void suppressSecondary(RuntimeException cause, RuntimeException secondary) {
    if (cause != secondary) {
      cause.addSuppressed(secondary);
    }
  }
}
