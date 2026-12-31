/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.common.jdbc.JdbcUrl;
import com.wxcount.common.jdbc.JdbcUrlParseException;
import com.wxcount.common.jdbc.JdbcUrlParser;
import com.wxcount.kailash.plugin.mysql.MysqlConnection;
import com.wxcount.kailash.plugin.mysql.MysqlIdentifierValidator;
import com.wxcount.kailash.plugin.mysql.MysqlSeedPayload;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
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
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

@Slf4j

@SuppressWarnings("PMD.CouplingBetweenObjects")
final class MysqlSlotLifecycle {

  record InstanceAddress(String host, Integer port) {

    private static final String PREFIX = "jdbc:mysql://";

    static InstanceAddress parse(String endpoint) {
      if (endpoint == null || !endpoint.startsWith(PREFIX)) {
        throw badEndpoint(endpoint, "must be the registered form jdbc:mysql://<host>[:<port>][/]");
      }
      JdbcUrl url;
      try {
        url = JdbcUrlParser.parse(endpoint);
      } catch (JdbcUrlParseException e) {

        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "invalid mysql instance endpoint: " + e.getMessage(),
            e);
      }

      if (url.query() != null) {
        throw badEndpoint(endpoint, "registration form must not carry a query string");
      }
      if (url.user() != null || url.password() != null) {
        throw badEndpoint(
            endpoint,
            "registration form must not carry userinfo (admin credentials travel in"
                + " adminCredentials)");
      }
      return new InstanceAddress(url.host(), url.port());
    }

    private static BadRequestException badEndpoint(String endpoint, String detail) {
      return new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid mysql instance endpoint: " + detail + ": " + endpoint);
    }
  }

  static final String DATABASE_PREFIX = "kg-";

  static final String USER_PREFIX = "ku_";

  private static final int LOCK_STRIPE_COUNT = 256;

  private static final ReentrantLock[] GROUP_LOCKS = new ReentrantLock[LOCK_STRIPE_COUNT];

  static {
    for (int i = 0; i < GROUP_LOCKS.length; i++) {
      GROUP_LOCKS[i] = new ReentrantLock();
    }
  }

  static ReentrantLock groupLockFor(InstanceHandle instance) {
    return lockForName(instance.name());
  }

  private static ReentrantLock lockForName(String instanceName) {
    return GROUP_LOCKS[Math.floorMod(instanceName.hashCode(), LOCK_STRIPE_COUNT)];
  }

  record DatabaseKey(String instanceName, String slotId) {}

  private final MysqlConnectionRegistry connections;

  private final CredentialGroupMembership groupMembership;

  private final SeedConnectionFactory seedConnections;

  private final ConcurrentMap<DatabaseKey, String> slotToDatabase = new ConcurrentHashMap<>();

  MysqlSlotLifecycle(
      MysqlConnectionRegistry connections,
      CredentialGroupMembership groupMembership,
      SeedConnectionFactory seedConnections) {
    this.connections = Objects.requireNonNull(connections, "connections");
    this.groupMembership = Objects.requireNonNull(groupMembership, "groupMembership");
    this.seedConnections = Objects.requireNonNull(seedConnections, "seedConnections");
  }

  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    if (Boolean.FALSE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "mysql driver does not support precreateResource=false (acquire always creates a database resource shell)");
    }
    String suffix = spec.suffix();
    boolean hasSuffix = suffix != null && !suffix.isEmpty();
    if (hasSuffix) {

      MysqlIdentifierValidator.validateSuffix(suffix, "suffix");
    }
    JdbcTemplate jdbc = connections.jdbcFor(connections.requireShellInstance(req));

    InstanceAddress address = InstanceAddress.parse(req.instance().endpoint());
    ReentrantLock lock = groupLockFor(req.instance());
    lock.lock();
    try {

      GroupMembership membership = joinGroup(req, jdbc);
      java.util.concurrent.atomic.AtomicBoolean accountCreated =
          new java.util.concurrent.atomic.AtomicBoolean(membership.reuse());

      String database = null;
      try {

        database =
            SlotNameDeriver.derive(
                req.slotId(),
                hasSuffix ? suffix : null,
                candidate ->
                    databaseExists(jdbc, candidate)
                        || databaseNameReserved(req.instance().name(), candidate));
        jdbc.execute("DROP DATABASE IF EXISTS `" + database + "`");
        jdbc.execute("CREATE DATABASE `" + database + "`");
        if (membership.createAccount()) {

          if (spec.requestedCredentials() != null
              && userAccountExists(jdbc, spec.requestedCredentials().username())) {
            throw new BadRequestException(
                SlotErrorCode.SPEC_FIELD_INVALID,
                "requestedCredentials.username already exists on the instance (foreign or"
                    + " infrastructure account): "
                    + spec.requestedCredentials().username());
          }

          jdbc.execute(
              "CREATE USER "
                  + userLiteral(membership.username())
                  + " IDENTIFIED BY "
                  + passwordLiteral(membership.password()));
          accountCreated.set(true);
          if (membership.shared()) {
            groupMembership.confirm(
                req.credentialGroupId(), req.slotId(), membership.password(), null);
          }
        }

        jdbc.execute("GRANT ALL ON `" + database + "`.* TO " + userLiteral(membership.username()));

        if (Boolean.TRUE.equals(spec.createSchemaPrivilege())) {
          String hexPrefix = DATABASE_PREFIX + SlotNameDeriver.hexOf(database) + "%";
          jdbc.execute(
              "GRANT ALL PRIVILEGES ON `"
                  + hexPrefix
                  + "`.* TO "
                  + userLiteral(membership.username()));
        }
      } catch (BadRequestException e) {

        dropDatabaseQuietly(jdbc, database);
        leaveGroup(req, membership, accountCreated.get());
        throw e;
      } catch (RuntimeException e) {
        rollbackAcquire(jdbc, req, database, membership, accountCreated.get(), e);
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
      DatabaseKey key = new DatabaseKey(req.instance().name(), req.slotId());
      slotToDatabase.put(key, database);
      log.info(
          "[mysql-driver] acquire ok: slotId={}, instance={}, user={}, database={}",
          req.slotId(),
          req.instance().name(),
          membership.username(),
          database);

      MysqlConnection connection =
          new MysqlConnection("mysql", address.host(), address.port(), database);
      return new AcquireResult(
          new SlotCredentials(membership.username(), membership.password(), null),
          database,
          connection);
    } finally {
      lock.unlock();
    }
  }

  @SuppressFBWarnings(
      value = "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE",
      justification =
          "Database name is validated by MysqlIdentifierValidator; seedSql is arbitrary client SQL and must be executed by statement.execute")
  public void provision(SeedRequest req, SeedPayload payload) {
    if (payload == null) {
      return;
    }
    if (!(payload instanceof MysqlSeedPayload mysqlSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be MysqlSeedPayload for mysql, got: " + payload.getClass().getName());
    }
    List<String> sqls = mysqlSeed.seedSql();
    if (sqls.isEmpty()) {
      return;
    }
    String database =
        MysqlIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    try (java.sql.Connection conn = seedConnections.connect(req);
        java.sql.Statement stmt = conn.createStatement()) {

      stmt.execute("USE `" + database + "`");
      for (String sql : sqls) {
        stmt.execute(sql);
      }
      log.info(
          "[mysql-driver] provision ok: slotId={}, database={}, seedSqlCount={}, identity=slot",
          req.slotId(),
          database,
          sqls.size());
    } catch (java.sql.SQLException e) {
      log.error(
          "[mysql-driver] provision failed: slotId={}, database={}, seedSqlCount={}",
          req.slotId(),
          database,
          sqls.size(),
          e);

      if (e.getErrorCode() == 1142 || e.getErrorCode() == 1044 || e.getErrorCode() == 1227) {
        throw new InternalErrorException(
            SlotErrorCode.PROVISION_FAILED,
            "seedSql executed as the slot user (least privilege: ALL on its own database only);"
                + " statement denied with error "
                + e.getErrorCode()
                + " — admin-level statements (CREATE USER/GRANT/cross-database) are outside the"
                + " slot user's privilege domain; cause: "
                + e.getMessage(),
            e);
      }

      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  public void deprovision(ShellRequest req) {
    if (req.credentialGroupId() != null
        && ("mysql-pending-" + req.slotId()).equals(req.resourceName())) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), false);
      return;
    }
    String database =
        MysqlIdentifierValidator.validateIdentifier(req.resourceName(), "resourceName");
    String username = requireSlotUsername(req);
    JdbcTemplate jdbc = connections.jdbcFor(connections.requireShellInstance(req));
    try {
      jdbc.execute("DROP DATABASE IF EXISTS `" + database + "`");
    } catch (DataAccessException e) {
      log.error(
          "[mysql-driver] deprovision failed: slotId={}, database={}", req.slotId(), database, e);
      throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
    }
    sweepConsumerCreatedDatabases(jdbc, req.slotId(), database);

    ReentrantLock lock = groupLockFor(req.instance());
    lock.lock();
    try {
      boolean groupEmpty;
      try {
        CredentialGroupLeaveResult result =
            req.credentialGroupId() == null
                ? new CredentialGroupLeaveResult(true, List.of())
                : groupMembership.leave(req.credentialGroupId(), req.slotId(), true);
        groupEmpty = result.last();
      } catch (NotFoundException groupMissing) {
        log.info(
            "[mysql-driver] deprovision group-row-missing recovery: user={}, idempotent DROP USER IF EXISTS",
            username);
        try {
          jdbc.execute("DROP USER IF EXISTS " + userLiteral(username));
        } catch (DataAccessException e) {
          log.error(
              "[mysql-driver] deprovision group-row-missing recovery DROP USER failed: user={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
        slotToDatabase.remove(new DatabaseKey(req.instance().name(), req.slotId()));
        return;
      }
      if (groupEmpty) {
        try {

          jdbc.execute("DROP USER IF EXISTS " + userLiteral(username));
        } catch (DataAccessException e) {

          log.error(
              "[mysql-driver] deprovision DROP USER failed (orphan user may remain, manual cleanup required): user={}",
              username,
              e);
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
      }
      slotToDatabase.remove(new DatabaseKey(req.instance().name(), req.slotId()));
    } finally {
      lock.unlock();
    }
    log.info(
        "[mysql-driver] deprovision ok: slotId={}, user={}, database={}",
        req.slotId(),
        username,
        database);
  }

  private boolean databaseNameReserved(String instanceName, String candidate) {
    return slotToDatabase.entrySet().stream()
        .anyMatch(
            entry ->
                entry.getKey().instanceName().equals(instanceName)
                    && candidate.equals(entry.getValue()));
  }

  static boolean databaseExists(JdbcTemplate jdbc, String name) {
    return !jdbc.queryForList(
            "SELECT schema_name FROM information_schema.schemata WHERE schema_name = ?",
            String.class,
            name)
        .isEmpty();
  }

  static boolean userExists(JdbcTemplate jdbc, String candidateFullName) {
    String username = USER_PREFIX + SlotNameDeriver.hexOf(candidateFullName);
    return !jdbc.queryForList("SELECT user FROM mysql.user WHERE user = ?", String.class, username)
        .isEmpty();
  }

  static boolean userAccountExists(JdbcTemplate jdbc, String username) {
    return !jdbc.queryForList("SELECT user FROM mysql.user WHERE user = ?", String.class, username)
        .isEmpty();
  }

  static void sweepConsumerCreatedDatabases(JdbcTemplate jdbc, String slotId, String database) {
    String hex = databaseHexOf(database);
    String hexPrefix = DATABASE_PREFIX + hex + "%";
    List<String> leftovers =
        jdbc.queryForList(
            "SELECT schema_name FROM information_schema.schemata WHERE schema_name LIKE ?",
            String.class,
            hexPrefix);
    for (String name : leftovers) {
      if (!name.startsWith(DATABASE_PREFIX + hex)) {

        log.warn(
            "[mysql-driver] sweep skipped out-of-prefix database: slotId={}, database={}",
            slotId,
            name);
        continue;
      }

      try {
        MysqlIdentifierValidator.validateIdentifier(name, "database");
      } catch (BadRequestException e) {
        log.warn(
            "[mysql-driver] sweep skipped invalid-identifier database: slotId={}, database={}, detail={}",
            slotId,
            name,
            e.getMessage());
        continue;
      }
      jdbc.execute("DROP DATABASE IF EXISTS `" + name + "`");
    }
    log.info(
        "[mysql-driver] prefix swept: slotId={}, prefix={}, databases={}",
        slotId,
        hexPrefix,
        leftovers);
  }

  static String databaseHexOf(String database) {
    if (database == null || !database.startsWith(DATABASE_PREFIX)) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "database does not carry prefix: " + database);
    }
    String rest = database.substring(DATABASE_PREFIX.length());
    int cut = rest.indexOf('-');
    String hex = cut < 0 ? rest : rest.substring(0, cut);
    if (hex.isEmpty()) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "database carries empty hex: " + database);
    }
    return hex;
  }

  String lookupDatabase(Slot slot) {
    ReentrantLock lock = lockForName(slot.instance().name());
    lock.lock();
    try {
      DatabaseKey key = new DatabaseKey(slot.instance().name(), slot.slotId());
      String database = slotToDatabase.get(key);
      if (database != null) {
        return database;
      }
      String resourceName = slot.resourceName();
      if (resourceName == null) {
        throw new SystemException(
            SystemErrorCode.ILLEGAL_STATE,
            "mysql slot has no database name mapping to look up, slotId="
                + slot.slotId()
                + " (possibly already released by deprovision or initial acquire failed, please retry).");
      }
      String resolved = MysqlIdentifierValidator.validateIdentifier(resourceName, "resourceName");
      slotToDatabase.put(key, resolved);
      return resolved;
    } finally {
      lock.unlock();
    }
  }

  static String requireSlotUsername(ShellRequest req) {
    if (req.slotUsername() == null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "mysql deprovision cannot locate credential group: slotId="
              + req.slotId()
              + " has no slot username (engine should carry the acquired username so deprovision"
              + " works after restart)");
    }
    return req.slotUsername();
  }

  static String userLiteral(String u) {
    return "'" + escapeStringLiteral(u) + "'@'%'";
  }

  static String passwordLiteral(String p) {
    return "'" + escapeStringLiteral(p) + "'";
  }

  static String escapeStringLiteral(String raw) {
    return raw.replace("\\", "\\\\").replace("'", "''");
  }

  private record GroupMembership(
      boolean createAccount, boolean reuse, boolean shared, String username, String password) {}

  private GroupMembership joinGroup(ShellRequest req, JdbcTemplate jdbc) {
    SlotCredentials requested = req.spec().requestedCredentials();
    if (req.credentialGroupId() == null) {
      SlotCredentials credentials =
          requested != null
              ? requested
              : new SlotCredentials(
                  USER_PREFIX
                      + SlotNameDeriver.hexOf(
                          SlotNameDeriver.derive(req.slotId(), null, c -> userExists(jdbc, c))),
                  UUID.randomUUID().toString().replace("-", ""),
                  null);
      return new GroupMembership(
          true, false, false, credentials.username(), credentials.password());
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
    boolean create = result.decision() == CredentialGroupJoinDecision.CREATE;
    return new GroupMembership(
        create,
        result.decision() == CredentialGroupJoinDecision.REUSE,
        true,
        result.username(),
        result.password());
  }

  private void leaveGroup(ShellRequest req, GroupMembership membership, boolean accountCreated) {
    if (membership.shared()) {
      groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated);
    }
  }

  private void rollbackAcquire(
      JdbcTemplate jdbc,
      ShellRequest req,
      String database,
      GroupMembership membership,
      boolean accountCreated,
      RuntimeException cause) {
    log.error(
        "[mysql-driver] acquire failed, rolling back: slotId={}, user={}, database={}, createAccount={}",
        req.slotId(),
        membership.username(),
        database,
        membership.createAccount(),
        cause);
    dropDatabaseQuietly(jdbc, database);
    if (!membership.shared()) {
      dropUserAfterFailedDerivedAcquire(jdbc, membership.username());
      return;
    }
    boolean last;
    try {
      CredentialGroupLeaveResult result =
          groupMembership.leave(req.credentialGroupId(), req.slotId(), accountCreated);
      last = result.last();
    } catch (NotFoundException missingGroup) {
      last = true;
    } catch (RuntimeException leaveFailure) {
      log.error(
          "[mysql-driver] acquire rollback leave failed: slotId={}, credentialGroupId={}",
          req.slotId(),
          req.credentialGroupId(),
          leaveFailure);
      last = false;
    }
    if (last) {
      dropUserAfterFailedDerivedAcquire(jdbc, membership.username());
    }
  }

  private void dropUserAfterFailedDerivedAcquire(JdbcTemplate jdbc, String username) {
    try {
      jdbc.execute("DROP USER IF EXISTS " + userLiteral(username));
    } catch (DataAccessException cleanupFailure) {
      log.error(
          "[mysql-driver] acquire rollback failed to drop user: user={}", username, cleanupFailure);
    }
  }

  static void dropDatabaseQuietly(JdbcTemplate jdbc, String database) {
    if (database == null) {
      return;
    }
    try {
      jdbc.execute("DROP DATABASE IF EXISTS `" + database + "`");
    } catch (DataAccessException cleanupFailure) {
      log.error(
          "[mysql-driver] acquire rollback failed to drop database (orphan database may remain, manual cleanup required): database={}",
          database,
          cleanupFailure);
    }
  }
}
