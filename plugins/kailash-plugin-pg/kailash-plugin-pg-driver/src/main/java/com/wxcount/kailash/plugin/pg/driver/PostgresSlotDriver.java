/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.pg.PgConnection;
import com.wxcount.kailash.plugin.pg.PgIdentifierValidator;
import com.wxcount.kailash.plugin.pg.PgSeedPayload;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.DriverCapability;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.PoolAction;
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

  private static final long BACKEND_TERMINATION_TIMEOUT_SECONDS = 10;

  private static final long BACKEND_TERMINATION_POLL_MILLIS = 20;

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
        instance ->
            PgInstanceConnections.workerJdbcTemplate(instance, properties.getWorkerPoolSize()),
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
    this(
        catalog,
        groupMembership,
        properties,
        snapshotStore,
        jdbcFactory,
        probeJdbcFactory,
        jdbcFactory,
        seedConnections,
        schemaDdlSource,
        meterRegistry);
  }

  public PostgresSlotDriver(
      InstanceCatalog catalog,
      CredentialGroupMembership groupMembership,
      PgPluginProperties properties,
      SnapshotStore snapshotStore,
      Function<InstanceHandle, JdbcTemplate> jdbcFactory,
      Function<InstanceHandle, JdbcTemplate> probeJdbcFactory,
      Function<InstanceHandle, JdbcTemplate> workerJdbcFactory,
      SeedConnectionFactory seedConnections,
      SchemaDdlSource schemaDdlSource,
      MeterRegistry meterRegistry) {
    this.catalog = catalog;
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
    this.properties = properties;
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry");
    this.connections = new PgInstanceConnections(jdbcFactory, probeJdbcFactory, workerJdbcFactory);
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
            "[pg-driver] phase timer failed after successful action, continuing: operation={},"
                + " phase={}",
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

  private void timeDriverPhase(
      String operation, String phase, Runnable action, boolean timerFailureFatal) {
    timeDriverPhase(
        operation,
        phase,
        () -> {
          action.run();
          return null;
        },
        timerFailureFatal);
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
  public Set<DriverCapability> capabilities() {
    return Set.of(DriverCapability.EMPTY_POOL);
  }

  @Override
  public void validateInstanceDeclaration(InstanceHandle instance) {
    SlotDriver.super.validateInstanceDeclaration(instance);
    PoolDeclarationValidator.validate(instance, properties.getMaxCapacity());
  }

  static boolean supportsPoolIdleTimeout(String version) {
    if (version == null) {
      return false;
    }
    String[] parts = version.trim().split("\\.");
    if (parts.length != 3) {
      return false;
    }
    try {
      int major = Integer.parseInt(parts[0]);
      int minor = Integer.parseInt(parts[1]);
      int patch = Integer.parseInt(parts[2]);
      return major > 1 || (major == 1 && minor > 26) || (major == 1 && minor == 26 && patch >= 2);
    } catch (NumberFormatException e) {
      return false;
    }
  }

  static String readPgbouncerVersion(Connection connection) throws SQLException {
    return connection
        .unwrap(org.postgresql.PGConnection.class)
        .getParameterStatus("pgbouncer.version");
  }

  private void validatePgbouncerVersion(InstanceHandle instance) {
    String endpoint = instance.attributes().get(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE);
    SlotCredentials credentials = instance.adminCredentials();
    try (Connection connection =
        DriverManager.getConnection(
            endpoint,
            credentials == null ? null : credentials.username(),
            credentials == null ? null : credentials.password())) {
      String version = readPgbouncerVersion(connection);
      if (!supportsPoolIdleTimeout(version)) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "instance "
                + instance.name()
                + " poolEndpoint must expose PgBouncer >= 1.26.2, got: "
                + version);
      }
      log.info(
          "[pg-driver] poolEndpoint version accepted: instance={}, pgbouncerVersion={}",
          instance.name(),
          version);
    } catch (SQLException e) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "instance " + instance.name() + " failed to read pgbouncer.version from poolEndpoint",
          e);
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  @Override
  public void prepareInstance(InstanceHandle instance) {
    List<String> extensions = properties.getExtensions();
    for (String ext : extensions) {
      extensionLiteral(ext);
    }
    if (Boolean.parseBoolean(instance.attributes().get(InstanceHandle.POOL_ENABLED_ATTRIBUTE))) {
      validatePgbouncerVersion(instance);
    }
    if (extensions.isEmpty()) {
      connections.retainOnly(instance);
      log.info(
          "[pg-driver] instance preparation skipped (empty extension list): instance={}",
          instance.name());
      return;
    }
    PgInstanceConnections.ConnectionLease lease = connections.leaseInstance(instance);
    try {
      JdbcTemplate jdbc = lease.jdbc();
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
        connections.retainOnly(instance);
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
                                + " (admin account lacks privilege? extension not trusted? fix the"
                                + " instance or kailash.plugin.pg.extensions)",
                            e);
                      }
                      throw e;
                    } finally {
                      restoreAutoCommit(conn);
                    }
                  });
      connections.retainOnly(instance);
      log.info(
          "[pg-driver] instance prepared: instance={}, extensions={}, newlyInstalled={}, took={}ms",
          instance.name(),
          extensions,
          newlyInstalled,
          TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
    } finally {
      lease.close();
    }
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
    try (PgInstanceConnections.ConnectionLease lease = connections.leaseProbe(instance)) {
      JdbcTemplate jdbc = lease.jdbc();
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

  private PgInstanceConnections.ConnectionLease probeJdbc(Slot slot) {
    InstanceDescriptor instance = slot.instance();
    if (instance == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return connections.leaseInstance(catalog.require(CATEGORY_ID, instance.name()));
  }

  @SuppressWarnings({
    "PMD.AvoidSynchronizedStatement",
    "PMD.NcssCount",
    "PMD.CloseResource"
  })
  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
    if (req.poolResourceId() != null) {
      try {
        AcquireResult result = acquirePooledShell(req);
        logLifecycle(
            "acquire",
            req,
            result.resourceName(),
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
        return result;
      } catch (RuntimeException | Error e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        throw e;
      }
    }
    ShellSpec spec = req.spec();

    if (Boolean.FALSE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "postgresql driver does not support precreateResource=false (acquire always creates an"
              + " empty schema resource)");
    }

    if (spec.requestedCredentials() != null && spec.requestedCredentials().username() != null) {
      validateRoleNameLength(spec.requestedCredentials().username());
    }

    String suffix =
        spec.suffix() == null ? null : PgIdentifierValidator.validate(spec.suffix(), "suffix");
    PgInstanceConnections.ConnectionLease lease =
        connections.leaseInstance(PgInstanceConnections.requireShellInstance(req));
    JdbcTemplate jdbc = lease.jdbc();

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
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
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
              "requestedCredentials.username already exists on the instance (foreign or"
                  + " infrastructure account): "
                  + spec.requestedCredentials().username());
        }
      } catch (RuntimeException e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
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
                          + passwordLiteral(membership.password())
                          + " CONNECTION LIMIT 10");

                  ddl.add(
                      "GRANT "
                          + roleLiteral(membership.username())
                          + " TO CURRENT_USER WITH SET TRUE, INHERIT FALSE");
                }

                ddl.add(
                    "GRANT USAGE, CREATE ON SCHEMA \""
                        + candidate
                        + "\" TO "
                        + roleLiteral(membership.username()));
                if (csp) {

                  ddl.add(
                      "GRANT CREATE ON DATABASE "
                          + databaseLiteral(currentDatabase(jdbc))
                          + " TO "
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
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        rollbackAcquire(jdbc, progress, membership, req, e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      } catch (RuntimeException e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);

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
        if (log.isDebugEnabled()) {
          log.debug(
              "[pg-driver] acquire ok: slotId={}, instance={}, role={}, schema={}",
              req.slotId(),
              req.instance().name(),
              membership.username(),
              progress.schema);
        }
        PgInstanceAddress consumer = consumerAddress(req.instance(), address);
        PgConnection connection =
            new PgConnection(
                "postgresql",
                consumer.host(),
                consumer.port(),
                consumer.database(),
                progress.schema + ",public",
                consumer.parameters());
        logLifecycle(
            "acquire",
            req,
            progress.schema,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
        return new AcquireResult(
            new SlotCredentials(membership.username(), membership.password(), null),
            progress.schema,
            connection);
      } catch (RuntimeException e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        rollbackAcquire(jdbc, progress, membership, req, e);
        throw e;
      }
    } finally {
      if (groupLock != null) {
        groupLock.unlock();
      }
      lease.close();
    }
  }

  private AcquireResult acquirePooledShell(ShellRequest req) {
    ShellSpec spec = req.spec();
    if (spec == null
        || Boolean.FALSE.equals(spec.precreateResource())
        || spec.requestedCredentials() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "pooled PostgreSQL acquire requires precreateResource=true and no requestedCredentials");
    }
    if (req.poolGeneration() == null
        || req.poolAttempt() == null
        || req.poolAttempt() < 1
        || req.poolNextSchema() == null
        || req.poolNextRole() == null
        || req.poolNextPassword() == null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "pooled PostgreSQL acquire requires generation, positive attempt and complete next"
              + " identity");
    }
    String schema = PgIdentifierValidator.validate(req.poolNextSchema(), "poolNextSchema");
    String role = PgIdentifierValidator.validate(req.poolNextRole(), "poolNextRole");
    AcquireResult result =
        createPooledShell(
                req.instance(),
                schema,
                role,
                req.poolNextPassword(),
                Boolean.TRUE.equals(spec.createSchemaPrivilege()))
            .withPoolIdentity(req.poolResourceId(), req.poolGeneration(), req.poolAttempt());
    timeDriverPhase(
        "acquire",
        "self-check",
        () ->
            verifyPooledShell(
                req.instance(), result, Boolean.TRUE.equals(spec.createSchemaPrivilege())),
        false);
    return result;
  }

  private AcquireResult createPooledShell(
      InstanceHandle instance, String schema, String role, String password, boolean csp) {
    return createPooledShell(instance, schema, role, password, csp, false);
  }

  @SuppressWarnings("PMD.CloseResource")
  private AcquireResult createPooledShell(
      InstanceHandle instance,
      String schema,
      String role,
      String password,
      boolean csp,
      boolean worker) {
    PgInstanceConnections.ConnectionLease lease =
        worker ? connections.leaseWorkerInstance(instance) : connections.leaseInstance(instance);
    try {
      return createPooledShell(instance, lease.jdbc(), schema, role, password, csp);
    } finally {
      lease.close();
    }
  }

  private AcquireResult createPooledShell(
      InstanceHandle instance,
      JdbcTemplate jdbc,
      String schema,
      String role,
      String password,
      boolean csp) {
    PgInstanceAddress address = PgInstanceAddress.parse(instance.endpoint());
    List<String> ddl = new ArrayList<>();
    ddl.add("CREATE SCHEMA \"" + schema + "\"");
    ddl.add(
        "CREATE ROLE "
            + roleLiteral(role)
            + " LOGIN PASSWORD "
            + passwordLiteral(password)
            + " CONNECTION LIMIT 10");
    ddl.add("GRANT " + roleLiteral(role) + " TO CURRENT_USER WITH SET TRUE, INHERIT FALSE");
    ddl.add("GRANT USAGE, CREATE ON SCHEMA \"" + schema + "\" TO " + roleLiteral(role));
    if (csp) {
      ddl.add(
          "GRANT CREATE ON DATABASE "
              + databaseLiteral(currentDatabase(jdbc))
              + " TO "
              + roleLiteral(role));
    }
    ddl.add(
        "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
            + schema
            + "\" GRANT ALL ON TABLES TO "
            + roleLiteral(role));
    ddl.add(
        "ALTER DEFAULT PRIVILEGES IN SCHEMA \""
            + schema
            + "\" GRANT ALL ON SEQUENCES TO "
            + roleLiteral(role));
    ReentrantLock databaseLock = csp ? databaseLockFor(instance) : null;
    if (databaseLock != null) {
      databaseLock.lock();
    }
    try {
      timeDriverPhase(
          "acquire",
          "schema",
          () ->
              jdbc.execute(
                  (ConnectionCallback<Void>)
                      connection -> {
                        try {
                          connection.setAutoCommit(false);
                          try (Statement statement = connection.createStatement()) {
                            statement.execute(String.join(";\n", ddl));
                            if (csp) {
                              verifyDatabaseCreatePrivilege(connection, role);
                            }
                          }
                          connection.commit();
                          return null;
                        } catch (SQLException | RuntimeException e) {
                          rollbackQuietly(connection);
                          throw e;
                        } finally {
                          restoreAutoCommit(connection);
                        }
                      }));
    } catch (DataAccessException e) {
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    } finally {
      if (databaseLock != null) {
        databaseLock.unlock();
      }
    }
    PgInstanceAddress consumer = consumerAddress(instance, address);
    PgConnection connection =
        new PgConnection(
            "postgresql",
            consumer.host(),
            consumer.port(),
            consumer.database(),
            schema + ",public",
            consumer.parameters());
    if (log.isDebugEnabled()) {
      log.debug(
          "[pg-driver] pooled shell created: instance={}, role={}, schema={}",
          instance.name(),
          role,
          schema);
    }
    return new AcquireResult(new SlotCredentials(role, password, null), schema, connection);
  }

  static PgInstanceAddress consumerAddress(InstanceHandle instance, PgInstanceAddress management) {
    String poolEndpoint = instance.attributes().get(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE);
    return poolEndpoint == null || poolEndpoint.isBlank()
        ? management
        : PgInstanceAddress.parse(poolEndpoint);
  }

  @Override
  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Schema name is validated by PgIdentifierValidator; seedSql is arbitrary client SQL and"
              + " must be executed by statement.execute")
  public void provision(SeedRequest req, SeedPayload payload) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("provision", req, "START", 0L, null);
    if (payload == null) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }
    if (!(payload instanceof PgSeedPayload pgSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be PgSeedPayload for postgresql, got: " + payload.getClass().getName());
    }
    List<String> sqls = pgSeed.seedSql();
    if (sqls.isEmpty()) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }
    String schema = PgIdentifierValidator.validate(req.resourceName(), "resourceName");

    try (Connection conn = seedConnections.connect(req);
        Statement stmt = conn.createStatement()) {

      stmt.execute("SET search_path TO \"" + schema + "\", public");
      for (String sql : sqls) {
        stmt.execute(sql);
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[pg-driver] provision slotId={}, schema={}, seedSqlCount={}, identity=slot",
            req.slotId(),
            schema,
            sqls.size());
      }
    } catch (SQLException e) {
      logLifecycle(
          "provision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error(
          "[pg-driver] provision failed, slotId={}, schema={}, seedSqlCount={}, sqlState={}",
          req.slotId(),
          schema,
          sqls.size(),
          e.getSQLState());

      if ("42501".equals(e.getSQLState())) {
        throw new InternalErrorException(
            SlotErrorCode.PROVISION_FAILED,
            "seedSql executed as the slot role (least privilege); statement denied with 42501"
                + " (permission denied) — admin-level statements such as CREATE EXTENSION go"
                + " through the KAILASH_PLUGIN_PG_EXTENSIONS preinstall list, installed once at"
                + " agent startup (changing the list requires an agent restart)");
      }
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED, "seedSql failed with SQLSTATE=" + e.getSQLState());
    }
  }

  @SuppressWarnings({
    "PMD.AvoidSynchronizedStatement",
    "PMD.CloseResource"
  })
  @Override
  public void deprovision(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    if (req.poolAction() == PoolAction.RECYCLE || req.poolAction() == PoolAction.DISCARD) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "pooled PostgreSQL "
              + req.poolAction()
              + " must use deprovisionPool, resourceId="
              + req.poolResourceId());
    }
    if (req.poolResourceId() != null) {
      try {
        deprovisionPooled(req);
        logLifecycle(
            "deprovision",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
        return;
      } catch (RuntimeException | Error e) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);
        throw e;
      }
    }
    String resourceName = req.resourceName();
    String slotId = req.slotId();

    if (slotId != null
        && !slotId.isEmpty()
        && PgSlotSpec.pendingResourceName(slotId).equals(resourceName)) {
      if (req.credentialGroupId() != null) {
        groupMembership.leave(req.credentialGroupId(), slotId, false);
      } else {
        if (log.isDebugEnabled()) {
          log.debug(
              "[pg-driver] deprovision skipped: request carries only the acquire placeholder; no"
                  + " addressable resource in this request, slotId={}, resourceName={}",
              slotId,
              resourceName);
        }
      }
      logLifecycle(
          "deprovision",
          req,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return;
    }
    String schema = PgIdentifierValidator.validate(resourceName, "resourceName");
    String username = requireSlotUsername(req);
    PgInstanceConnections.ConnectionLease lease =
        connections.leaseInstance(PgInstanceConnections.requireShellInstance(req));
    JdbcTemplate jdbc = lease.jdbc();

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
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            groupMissing);

        groupEmpty = true;
        if (log.isDebugEnabled()) {
          log.debug(
              "[pg-driver] deprovision group-row-missing recovery before revoke: role={}, schema={},"
                  + " treating as last member",
              username,
              schema);
        }
      }
      if (groupEmpty) {
        timeDriverPhase(
            "deprovision", "revoke", () -> revokeAndTerminateBackends(jdbc, username, schema));
      }
      timeDriverPhase(
          "deprovision",
          "schema",
          () -> jdbc.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE"));
      if (groupEmpty) {

        timeDriverPhase(
            "deprovision",
            "credentials",
            () -> dropRoleAfterBackendsGone(jdbc, username, req.instance()));
      }
    } catch (DataAccessException e) {
      logLifecycle(
          "deprovision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[pg-driver] deprovision failed, slotId={}, schema={}", req.slotId(), schema, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    } finally {
      groupLock.unlock();
      lease.close();
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[pg-driver] deprovision ok: slotId={}, role={}, schema={}",
          req.slotId(),
          username,
          schema);
    }
  }

  @SuppressWarnings("PMD.NPathComplexity")
  private AcquireResult deprovisionPooled(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    PoolAction action = req.poolAction();
    if (action == null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "pooled deprovision requires poolAction, resourceId=" + req.poolResourceId());
    }
    if (req.poolGeneration() == null
        || req.poolGeneration() < 0
        || req.poolAttempt() == null
        || req.poolAttempt() < 1) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "pooled deprovision requires non-negative generation and positive attempt");
    }
    if (action == PoolAction.RECYCLE
        && (req.poolNextSchema() == null
            || req.poolNextRole() == null
            || req.poolNextPassword() == null)) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "RECYCLE requires the complete next-generation identity");
    }
    String schema =
        req.resourceName() == null
            ? null
            : PgIdentifierValidator.validate(req.resourceName(), "resourceName");
    String role = req.slotUsername();
    if (role == null && schema != null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "pooled deprovision cannot locate current role for resource " + req.poolResourceId());
    }
    InstanceHandle cleanupInstance = cleanupInstance(req);
    boolean worker = action != PoolAction.REVOKE || Boolean.TRUE.equals(req.poolWorker());
    PgInstanceConnections.ConnectionLease cleanupLease =
        worker
            ? connections.leaseWorkerInstance(cleanupInstance)
            : connections.leaseInstance(cleanupInstance);
    try {
      if (action == PoolAction.REVOKE) {
        JdbcTemplate jdbc = cleanupLease.jdbc();
        timeDriverPhase(
            "deprovision", "revoke", () -> revokeAndTerminateBackends(jdbc, role, schema), false);
        logPoolAction(action, req, schema, (System.nanoTime() - lifecycleStartedAt) / 1_000_000L);
        return null;
      }
      JdbcTemplate cleanup = cleanupLease.jdbc();
      if (role != null) {
        timeDriverPhase(
            action.name(),
            "revoke",
            () -> revokeAndTerminateBackends(cleanup, role, schema),
            false);
        timeDriverPhase(
            action.name(), "drop-schema", () -> dropSchemaWithLockTimeout(cleanup, schema));
        timeDriverPhase(
            action.name(),
            "drop-role",
            () -> dropRoleAfterBackendsGone(cleanup, role, cleanupInstance));
      }
      if (action == PoolAction.DISCARD
          && req.poolNextSchema() == null
          && req.poolNextRole() == null
          && req.poolNextPassword() == null) {
        logPoolAction(action, req, schema, (System.nanoTime() - lifecycleStartedAt) / 1_000_000L);
        return null;
      }
      String nextSchema = PgIdentifierValidator.validate(req.poolNextSchema(), "poolNextSchema");
      String nextRole = PgIdentifierValidator.validate(req.poolNextRole(), "poolNextRole");
      dropPoolIdentity(cleanupInstance, nextSchema, nextRole, action);
      if (!Objects.equals(cleanupInstance.endpoint(), req.instance().endpoint())) {
        dropPoolIdentity(req.instance(), nextSchema, nextRole, action);
      }
      if (action == PoolAction.DISCARD) {
        logPoolAction(action, req, schema, (System.nanoTime() - lifecycleStartedAt) / 1_000_000L);
        return null;
      }
      boolean sameInstance = Objects.equals(cleanupInstance.endpoint(), req.instance().endpoint());
      AcquireResult result =
          (sameInstance
                  ? createPooledShell(
                      req.instance(),
                      cleanup,
                      nextSchema,
                      nextRole,
                      req.poolNextPassword(),
                      Boolean.TRUE.equals(req.spec().createSchemaPrivilege()))
                  : createPooledShell(
                      req.instance(),
                      nextSchema,
                      nextRole,
                      req.poolNextPassword(),
                      Boolean.TRUE.equals(req.spec().createSchemaPrivilege()),
                      true))
              .withPoolIdentity(req.poolResourceId(), req.poolGeneration(), req.poolAttempt());
      timeDriverPhase(
          action.name(),
          "self-check",
          () -> {
            if (sameInstance) {
              verifyPooledShell(
                  req.instance(),
                  cleanup,
                  result,
                  Boolean.TRUE.equals(req.spec().createSchemaPrivilege()));
            } else {
              verifyPooledShell(
                  req.instance(),
                  result,
                  Boolean.TRUE.equals(req.spec().createSchemaPrivilege()),
                  true);
            }
          },
          false);
      logPoolAction(action, req, nextSchema, (System.nanoTime() - lifecycleStartedAt) / 1_000_000L);
      return result;
    } catch (DataAccessException e) {
      log.error(
          "[pg-driver] pooled {} failed, resourceId={}, role={}, schema={}",
          action,
          req.poolResourceId(),
          role,
          schema,
          e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    } finally {
      cleanupLease.close();
      if (!cleanupInstance.equals(req.instance())) {
        connections.evict(cleanupInstance);
      }
    }
  }

  @Override
  public AcquireResult deprovisionPool(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return deprovisionPooled(req);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "deprovision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "deprovision",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static InstanceHandle cleanupInstance(ShellRequest req) {
    InstanceHandle current = req.instance();
    String endpoint =
        req.poolPrepareEndpoint() == null ? current.endpoint() : req.poolPrepareEndpoint();
    Map<String, String> attributes = new LinkedHashMap<>(current.attributes());
    if (req.poolPreparePoolEndpoint() != null) {
      attributes.put(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE, req.poolPreparePoolEndpoint());
    }
    return new InstanceHandle(
        current.name(),
        current.category(),
        current.version(),
        endpoint,
        current.managementUrl(),
        current.adminCredentials(),
        attributes);
  }

  private void logPoolAction(PoolAction action, ShellRequest req, String schema, long durationMs) {
    logLifecycle(action.name(), req, schema, "SUCCESS", durationMs, null);
  }

  private void dropPoolIdentity(
      InstanceHandle instance, String schema, String role, PoolAction action) {
    try (PgInstanceConnections.ConnectionLease lease = connections.leaseWorkerInstance(instance)) {
      JdbcTemplate jdbc = lease.jdbc();
      timeDriverPhase(
          action.name(),
          "next-revoke",
          () -> revokeAndTerminateBackends(jdbc, role, schema),
          false);
      timeDriverPhase(action.name(), "next-schema", () -> dropSchemaWithLockTimeout(jdbc, schema));
      timeDriverPhase(
          action.name(), "next-role", () -> dropRoleAfterBackendsGone(jdbc, role, instance));
    }
  }

  private static void dropSchemaWithLockTimeout(JdbcTemplate jdbc, String schema) {
    if (schema == null) {
      return;
    }
    String validated = PgIdentifierValidator.validate(schema, "schema");
    jdbc.execute(
        (ConnectionCallback<Void>)
            connection -> {
              try {
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                  statement.execute("SET LOCAL lock_timeout = '5s'");
                  statement.execute("DROP SCHEMA IF EXISTS \"" + validated + "\" CASCADE");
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
  }

  private void verifyPooledShell(
      InstanceHandle instance, AcquireResult result, boolean databaseCreate) {
    verifyPooledShell(instance, result, databaseCreate, false);
  }

  private void verifyPooledShell(
      InstanceHandle instance, AcquireResult result, boolean databaseCreate, boolean worker) {
    try (PgInstanceConnections.ConnectionLease lease =
        worker ? connections.leaseWorkerInstance(instance) : connections.leaseInstance(instance)) {
      verifyPooledShell(instance, lease.jdbc(), result, databaseCreate);
    }
  }

  private void verifyPooledShell(
      InstanceHandle instance, JdbcTemplate admin, AcquireResult result, boolean databaseCreate) {
    String poolEndpoint = instance.attributes().get(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE);
    if (poolEndpoint == null || poolEndpoint.isBlank()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "pooled PostgreSQL operation requires instance poolEndpoint");
    }
    PgInstanceAddress.parse(poolEndpoint);
    String selfCheckUrl =
        Objects.requireNonNull(
            ((PgConnection) result.connection()).deriveUrls(null).get("jdbc"),
            "pooled connection JDBC URL is missing");
    String role = result.credentials().username();
    String schema = result.resourceName();
    try (Connection connection =
        DriverManager.getConnection(selfCheckUrl, role, result.credentials().password())) {
      connection.setAutoCommit(false);
      long backendPid;
      try {
        try (Statement statement = connection.createStatement()) {
          statement.execute("SET LOCAL lock_timeout = '5s'");
          try (ResultSet rs = statement.executeQuery("SELECT pg_backend_pid()")) {
            if (!rs.next()) {
              throw new InternalErrorException(
                  SlotErrorCode.DEPROVISION_FAILED, "self-check backend pid missing");
            }
            backendPid = rs.getLong(1);
          }
          try (ResultSet rs = statement.executeQuery("SELECT 1")) {
            if (!rs.next() || rs.getInt(1) != 1) {
              throw new InternalErrorException(
                  SlotErrorCode.DEPROVISION_FAILED, "poolEndpoint SELECT 1 failed");
            }
          }
          try (ResultSet rs = statement.executeQuery("SELECT current_user, current_schema()")) {
            if (!rs.next() || !role.equals(rs.getString(1)) || !schema.equals(rs.getString(2))) {
              throw new InternalErrorException(
                  SlotErrorCode.DEPROVISION_FAILED, "poolEndpoint identity/search_path mismatch");
            }
          }
          try (ResultSet rs =
              statement.executeQuery(
                  "SELECT has_schema_privilege(current_user, current_schema(), 'USAGE,CREATE')")) {
            if (!rs.next() || !rs.getBoolean(1)) {
              throw new InternalErrorException(
                  SlotErrorCode.DEPROVISION_FAILED, "schema privilege self-check failed");
            }
          }
          if (databaseCreate) {
            try (ResultSet rs =
                statement.executeQuery(
                    "SELECT has_database_privilege(current_user, current_database(), 'CREATE')")) {
              if (!rs.next() || !rs.getBoolean(1)) {
                throw new InternalErrorException(
                    SlotErrorCode.DEPROVISION_FAILED, "database privilege self-check failed");
              }
            }
          }
        }
        connection.commit();
      } catch (SQLException | RuntimeException e) {
        rollbackQuietly(connection);
        throw e;
      }
      long settings =
          Objects.requireNonNull(
              admin.queryForObject(
                  "SELECT count(*) FROM pg_db_role_setting WHERE setrole = ?::regrole",
                  Long.class,
                  role),
              "role setting count is null");
      long otherBackends =
          Objects.requireNonNull(
              admin.queryForObject(
                  "SELECT count(*) FROM pg_stat_activity WHERE usename = ? AND pid <> ?",
                  Long.class,
                  role,
                  backendPid),
              "backend count is null");
      Long prepared = admin.queryForObject("SHOW max_prepared_transactions", Long.class);
      if (settings != 0 || otherBackends != 0 || prepared == null || prepared != 0) {
        throw new InternalErrorException(
            SlotErrorCode.DEPROVISION_FAILED,
            "pooled self-check rejected resource: roleSettings="
                + settings
                + ", otherBackends="
                + otherBackends
                + ", maxPreparedTransactions="
                + prepared);
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[pg-driver] pooled self-check passed: resource={}, role={}, schema={},"
                + " databaseCreate={}",
            result.poolResourceId(),
            role,
            schema,
            databaseCreate);
      }
    } catch (SQLException e) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "poolEndpoint self-check connection failed", e);
    }
  }

  @Override
  public String snapshot(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("snapshot", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return snapshotManager.snapshot(req);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "snapshot",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      snapshotManager.restoreSameNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreSameNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);

    logLifecycle(
        "restoreSameNamespace",
        req,
        "SUCCESS",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        null);
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);

    logLifecycle(
        "restoreCrossNamespace",
        req,
        "SUCCESS",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        null);
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      snapshotManager.restoreCrossNamespace(req, snapshotRef);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "restoreCrossNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "restoreCrossNamespace",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeHealth", slot, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      try (PgInstanceConnections.ConnectionLease lease = probeJdbc(slot)) {
        return PgProbe.health(lease.jdbc(), slot);
      }
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeHealth",
            slot,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeLogs", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return PgProbe.logs(req.slotId(), page, size, query);
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeLogs", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeLogs",
            req,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeStats", slot, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      try (PgInstanceConnections.ConnectionLease lease = probeJdbc(slot)) {
        return PgProbe.stats(lease.jdbc(), slot);
      }
    } catch (RuntimeException | Error e) {
      lifecycleFailed = true;
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      throw e;
    } finally {
      if (!lifecycleFailed) {
        logLifecycle(
            "probeStats",
            slot,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
      }
    }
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
            "SELECT 1 FROM pg_database d WHERE d.datname = current_database() AND EXISTS (SELECT 1"
                + " FROM aclexplode(coalesce(d.datacl, acldefault('d', d.datdba))) a WHERE"
                + " a.grantee = (SELECT oid FROM pg_roles WHERE rolname = ?))",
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

  static void revokeAndTerminateBackends(JdbcTemplate jdbc, String role, String schema) {
    String validatedSchema = PgIdentifierValidator.validate(schema, "schema");
    if (!roleAccountExists(jdbc, role)) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[pg-driver] revoke skipped because role is absent: role={}, schema={}",
            role,
            validatedSchema);
      }
      return;
    }
    boolean schemaExists =
        !jdbc.queryForList(
                "SELECT 1 FROM pg_namespace WHERE nspname = ?", String.class, validatedSchema)
            .isEmpty();
    if (log.isDebugEnabled()) {
      log.debug(
          "[pg-driver] revoke prepare: role={}, schema={}, roleExists=true, schemaExists={}",
          role,
          validatedSchema,
          schemaExists);
    }
    jdbc.execute(
        (ConnectionCallback<Void>)
            connection -> {
              try {
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                  statement.execute("ALTER ROLE " + roleLiteral(role) + " NOLOGIN");
                  if (schemaExists) {
                    statement.execute(
                        "REVOKE ALL PRIVILEGES ON SCHEMA \""
                            + validatedSchema
                            + "\" FROM "
                            + roleLiteral(role));
                  }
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

    List<Long> backendPids =
        jdbc.queryForList("SELECT pid FROM pg_stat_activity WHERE usename = ?", Long.class, role);
    int terminateCalls = 0;
    if (!backendPids.isEmpty()) {
      jdbc.execute(
          (ConnectionCallback<Void>)
              connection -> {
                try {
                  connection.setAutoCommit(false);
                  try (Statement statement = connection.createStatement()) {

                    statement.execute("SET LOCAL ROLE " + roleLiteral(role));
                    try (PreparedStatement terminate =
                        connection.prepareStatement("SELECT pg_terminate_backend(?::integer)")) {
                      for (Long backendPid : backendPids) {
                        terminate.setLong(1, backendPid);
                        try (ResultSet ignored = terminate.executeQuery()) {
                          if (!ignored.next()) {
                            throw new InternalErrorException(
                                SlotErrorCode.DEPROVISION_FAILED,
                                "pg_terminate_backend returned no row for pid=" + backendPid);
                          }
                        }
                      }
                    }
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
      terminateCalls = backendPids.size();
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[pg-driver] backend termination requested: role={}, found={}, terminateCalls={}",
          role,
          backendPids.size(),
          terminateCalls);
    }

    long deadline =
        System.nanoTime() + TimeUnit.SECONDS.toNanos(BACKEND_TERMINATION_TIMEOUT_SECONDS);
    long remaining = roleBackendCount(jdbc, role);
    while (remaining > 0) {
      if (System.nanoTime() >= deadline) {
        log.error(
            "[pg-driver] role backend termination timed out: role={}, remaining={},"
                + " timeoutSeconds={}",
            role,
            remaining,
            BACKEND_TERMINATION_TIMEOUT_SECONDS);
        throw new InternalErrorException(
            SlotErrorCode.DEPROVISION_FAILED,
            "role backend termination timed out: role="
                + role
                + ", remaining="
                + remaining
                + ", timeoutSeconds="
                + BACKEND_TERMINATION_TIMEOUT_SECONDS);
      }
      try {
        Thread.sleep(BACKEND_TERMINATION_POLL_MILLIS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new InternalErrorException(
            SlotErrorCode.DEPROVISION_FAILED,
            "interrupted while waiting for role backends to terminate: role=" + role,
            e);
      }
      remaining = roleBackendCount(jdbc, role);
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[pg-driver] role backends confirmed gone: role={}, remaining=0, timeoutSeconds={}",
          role,
          BACKEND_TERMINATION_TIMEOUT_SECONDS);
    }
  }

  private static long roleBackendCount(JdbcTemplate jdbc, String role) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_stat_activity WHERE usename = ?", Long.class, role),
        "role backend count query returned null");
  }

  static void dropRoleAfterBackendsGone(JdbcTemplate jdbc, String role, InstanceHandle instance) {
    boolean roleExists = roleAccountExists(jdbc, role);
    if (!roleExists) {
      jdbc.execute("DROP ROLE IF EXISTS " + roleLiteral(role));
      return;
    }
    if (roleBackendCount(jdbc, role) > 0) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "cannot drop role while backends remain: role=" + role);
    }

    boolean holdsDatabasePrivilege = roleHoldsDatabasePrivilege(jdbc, role);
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
                    statement.execute("SET LOCAL lock_timeout = '5s'");
                    if (holdsDatabasePrivilege) {
                      statement.execute(
                          "REVOKE ALL PRIVILEGES ON DATABASE "
                              + databaseLiteral(database)
                              + " FROM "
                              + roleLiteral(role));
                    }

                    statement.execute(
                        "GRANT "
                            + roleLiteral(role)
                            + " TO CURRENT_USER WITH SET TRUE, INHERIT FALSE");
                    statement.execute("SET ROLE " + roleLiteral(role));
                    statement.execute("DROP OWNED BY " + roleLiteral(role) + " CASCADE");
                    statement.execute("RESET ROLE");
                    statement.execute("DROP ROLE IF EXISTS " + roleLiteral(role));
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
          "invalid extension name (PG extension name rule: lowercase letter first, then lowercase"
              + " letters/digits/underscores): "
              + extension);
    }
    return "\"" + extension + "\"";
  }

  private static String databaseLiteral(String database) {
    return "\"" + database.replace("\"", "\"\"") + "\"";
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
          "[pg-driver] acquire failed, rolling back: role={}, schema={}, createAccount={},"
              + " schemaCreated={}, roleCreated={}",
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
    boolean deleteRole;
    if (membership.shared()) {
      try {
        deleteRole =
            groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated).last()
                && accountCreated;
      } catch (NotFoundException missingGroup) {
        deleteRole = accountCreated;
        if (log.isDebugEnabled()) {
          log.debug(
              "[pg-driver] acquire rollback group-row-missing before revoke: role={}, schema={},"
                  + " accountCreated={}, deleteRole={}",
              membership.username(),
              progress.schema,
              accountCreated,
              deleteRole);
        }
      } catch (RuntimeException leaveFailure) {
        log.error(
            "[pg-driver] acquire rollback leave failed (slot count may remain elevated, manual"
                + " cleanup needed): slotId={}, credentialGroupId={}",
            req.slotId(),
            req.credentialGroupId(),
            leaveFailure);
        suppressSecondary(cause, leaveFailure);
        return;
      }
    } else {
      deleteRole = progress.roleCreated;
    }

    if (deleteRole) {
      try {
        revokeAndTerminateBackends(jdbc, membership.username(), progress.schema);
      } catch (RuntimeException cleanupFailure) {
        log.error(
            "[pg-driver] acquire rollback revoke or terminate failed (role and schema may remain,"
                + " manual cleanup needed): role={}, schema={}",
            membership.username(),
            progress.schema,
            cleanupFailure);
        suppressSecondary(cause, cleanupFailure);
        return;
      }
    }
    if (progress.schemaCreated) {
      try {
        jdbc.execute("DROP SCHEMA IF EXISTS \"" + progress.schema + "\" CASCADE");
      } catch (RuntimeException cleanupFailure) {
        log.error(
            "[pg-driver] acquire rollback delete schema failed (orphan schema may remain, manual"
                + " cleanup needed): schema={}",
            progress.schema,
            cleanupFailure);
        suppressSecondary(cause, cleanupFailure);
      }
    }
    if (deleteRole) {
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
      dropRoleAfterBackendsGone(jdbc, role, instance);
    } catch (RuntimeException cleanupFailure) {
      log.error(
          "[pg-driver] acquire rollback delete role failed (orphan role may remain, manual cleanup"
              + " needed): role={}",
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

  private void logLifecycle(
      String operation,
      ShellRequest req,
      String resourceName,
      String outcome,
      long durationMs,
      Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        resourceName,
        req.poolResourceId(),
        req.poolGeneration(),
        req.poolAction(),
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, ShellRequest req, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        req.resourceName(),
        req.poolResourceId(),
        req.poolGeneration(),
        req.poolAction(),
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, SeedRequest req, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        req.slotId(),
        req.instance() == null ? null : req.instance().name(),
        req.resourceName(),
        req.poolResourceId(),
        req.poolGeneration(),
        null,
        req.requestId(),
        req.operationId(),
        req.agentId(),
        req.poolAttempt(),
        durationMs,
        failure);
  }

  private void logLifecycle(
      String operation, Slot slot, String outcome, long durationMs, Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        slot.slotId(),
        slot.instance() == null ? null : slot.instance().name(),
        slot.resourceName(),
        null,
        null,
        null,
        null,
        null,
        slot.instance() == null ? null : slot.instance().agentId(),
        null,
        durationMs,
        failure);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  private void logLifecycle(
      String operation,
      String outcome,
      String slotId,
      String instanceName,
      String resourceName,
      String poolResourceId,
      Long poolGeneration,
      PoolAction poolAction,
      String requestId,
      String operationId,
      String agentId,
      Long attempt,
      long durationMs,
      Throwable failure) {
    if (failure == null) {
      log.info(
          "[pg-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} poolResourceId={} poolGeneration={} poolAction={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
          poolResourceId,
          poolGeneration,
          poolAction,
          requestId,
          operationId,
          agentId,
          attempt,
          durationMs,
          outcome);
    } else {
      log.error(
          "[pg-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} poolResourceId={} poolGeneration={} poolAction={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={} errorType={} errorReason={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
          poolResourceId,
          poolGeneration,
          poolAction,
          requestId,
          operationId,
          agentId,
          attempt,
          durationMs,
          outcome,
          failure.getClass().getSimpleName(),
          safeFailureReason(failure));
    }
  }

  private static String safeFailureReason(Throwable failure) {
    if (failure instanceof BaseException base) {
      return base.getCode();
    }
    if (failure instanceof SQLException sql && sql.getSQLState() != null) {
      return sql.getSQLState();
    }
    if (failure instanceof UnsupportedOperationException) {
      return "unsupported_operation";
    }
    return "unclassified";
  }
}
