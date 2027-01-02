/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.redis.RedisConnection;
import com.wxcount.kailash.plugin.redis.RedisSeedPayload;
import com.wxcount.kailash.plugin.redis.RedisSeedSpec;
import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
import com.wxcount.kailash.redis.common.AclRuleComposer;
import com.wxcount.kailash.redis.common.KeySnapshot;
import com.wxcount.kailash.redis.common.RedisSnapshotCodec;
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
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.params.RestoreParams;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.resps.ScanResult;
import tools.jackson.core.JacksonException;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
public class RedisSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "redis";

  public static final int DB_COUNT = com.wxcount.kailash.plugin.redis.RedisSpecModule.DB_COUNT;

  public static final String SNAPSHOT_REF_PREFIX = "redis-snap-";

  public static String aclUserName(String slotId) {
    return "slot-" + slotId;
  }

  private final InstanceCatalog catalog;

  private final Function<InstanceHandle, Jedis> jedisFactory;

  private final SnapshotStore snapshotStore;

  private final RedisPluginProperties properties;

  public RedisSlotDriver(
      InstanceCatalog catalog, SnapshotStore snapshotStore, RedisPluginProperties properties) {
    this(catalog, snapshotStore, properties, RedisSlotDriver::adminJedis);
  }

  public RedisSlotDriver(
      InstanceCatalog catalog,
      SnapshotStore snapshotStore,
      RedisPluginProperties properties,
      Function<InstanceHandle, Jedis> jedisFactory) {
    this.catalog = catalog;
    this.snapshotStore = snapshotStore;
    this.properties = properties;
    this.jedisFactory = jedisFactory;
  }

  @Override
  public String categoryId() {
    return CATEGORY_ID;
  }

  @Override
  public int maxCapacity() {
    return DB_COUNT;
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return SlotDrivers.pickResourceSlot(existingResourceNames, DB_COUNT);
  }

  @Override
  public List<String> supportedVersions() {
    return List.of("8");
  }

  @Override
  public boolean requiresInstances() {
    return true;
  }

  @Override
  public boolean requiresAdminCredentials() {
    return false;
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    try (Jedis jedis = jedisFactory.apply(instance)) {
      jedis.ping();
      return InstanceHealth.up("PING ok");
    } catch (BadRequestException e) {

      throw e;
    } catch (RuntimeException e) {

      log.warn(
          "[redis-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("PING failed: " + e.getMessage());
    }
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
    ShellSpec spec = req.spec();

    if (spec.requestedCredentials() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "redis driver does not support credential groups (requestedCredentials); supported by"
              + " the minio, postgresql, elasticsearch, mysql and rabbitmq drivers");
    }
    if (spec.precreateResource() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "redis driver does not support precreateResource override (shared instance with db index"
              + " isolation, no resource entity to create)");
    }
    InstanceHandle instance = requireShellInstance(req);

    HostAndPort address = registeredAddress(instance);
    int dbIndex = lookupDbIndex(req.resourceName());

    String aclUser = aclUserName(req.slotId());

    String channelPrefix = SlotNameDeriver.derive(req.slotId(), null, c -> false).replace('-', '_');
    String slotPassword = null;

    try (Jedis jedis = jedisFactory.apply(instance)) {
      try {
        jedis.select(dbIndex);
        jedis.flushDB();

        slotPassword = jedis.aclGenPass();
        jedis.aclSetUser(aclUser, AclRuleComposer.slotAclRules(slotPassword, channelPrefix));

        if (log.isDebugEnabled()) {
          log.debug(
              "[redis-driver] acquire ok: slotId={}, instance={}, dbIndex={}, aclUser={},"
                  + " channelPrefix={}",
              req.slotId(),
              instance.name(),
              dbIndex,
              aclUser,
              channelPrefix);
        }

        logLifecycle(
            "acquire",
            req,
            String.valueOf(dbIndex),
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
        return new AcquireResult(
            new SlotCredentials(aclUser, slotPassword, null),
            String.valueOf(dbIndex),
            new RedisConnection(
                "redis", address.getHost(), address.getPort(), dbIndex, channelPrefix));
      } catch (RuntimeException e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        log.error(
            "[redis-driver] acquire failed: slotId={}, instance={}, dbIndex={}",
            req.slotId(),
            instance.name(),
            dbIndex,
            e);
        if (slotPassword != null) {

          aclDelUserQuietly(jedis, aclUser, req.slotId());
        }
        flushQuietly(jedis, dbIndex, "acquire", req.slotId());
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
    }
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("provision", req, "START", 0L, null);
    if (payload == null) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }
    if (!(payload instanceof RedisSeedPayload redisSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be RedisSeedPayload for redis, got: " + payload.getClass().getName());
    }
    if (redisSeed.entries().isEmpty()) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }
    int dbIndex = lookupDbIndex(req.resourceName());

    RedisConnection connection = (RedisConnection) req.connection();
    try (Jedis jedis = new Jedis(connection.host(), connection.port())) {
      SlotCredentials cred = req.slotCredentials();

      jedis.auth(cred.username(), cred.password());
      jedis.select(dbIndex);
      for (RedisSeedSpec.SeedEntry entry : redisSeed.entries()) {
        jedis.set(entry.key().getBytes(StandardCharsets.UTF_8), entry.value());
        if (entry.ttlSeconds() != null) {
          jedis.expire(entry.key().getBytes(StandardCharsets.UTF_8), entry.ttlSeconds());
        }
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[redis-driver] provision ok: slotId={}, dbIndex={}, entries={}, identity=slot",
            req.slotId(),
            dbIndex,
            redisSeed.entries().size());
      }
    } catch (RuntimeException e) {
      logLifecycle(
          "provision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[redis-driver] provision failed: slotId={}, dbIndex={}", req.slotId(), dbIndex, e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    InstanceHandle instance = requireShellInstance(req);
    String aclUser = aclUserName(req.slotId());
    int dbIndex;
    try {
      dbIndex = lookupDbIndex(req.resourceName());
    } catch (SystemException corrupt) {
      logLifecycle(
          "deprovision",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          corrupt);

      try (Jedis jedis = jedisFactory.apply(instance)) {
        boolean aclRemoved = aclDelUserQuietly(jedis, aclUser, req.slotId());
        if (log.isDebugEnabled()) {
          log.debug(
              "[redis-driver] deprovision aborted by corrupt slot row, acl user cleanup attempted:"
                  + " slotId={}, aclUser={}, aclRemoved={}",
              req.slotId(),
              aclUser,
              aclRemoved);
        }
      } catch (RuntimeException cleanupChannel) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            cleanupChannel);
        log.warn(
            "[redis-driver] acl user cleanup channel also failed: slotId={}, aclUser={}",
            req.slotId(),
            aclUser,
            cleanupChannel);
      }
      throw corrupt;
    }
    try (Jedis jedis = jedisFactory.apply(instance)) {
      try {
        jedis.select(dbIndex);
        jedis.flushDB();
        boolean aclRemoved = aclDelUserQuietly(jedis, aclUser, req.slotId());
        if (log.isDebugEnabled()) {
          log.debug(
              "[redis-driver] deprovision ok: slotId={}, instance={}, dbIndex={}, aclUser={},"
                  + " aclRemoved={}",
              req.slotId(),
              instance.name(),
              dbIndex,
              aclUser,
              aclRemoved);
        }
      } catch (RuntimeException e) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);

        boolean aclRemoved = aclDelUserQuietly(jedis, aclUser, req.slotId());
        log.error(
            "[redis-driver] deprovision failed: slotId={}, instance={}, dbIndex={}, aclRemoved={}",
            req.slotId(),
            instance.name(),
            dbIndex,
            aclRemoved,
            e);
        throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
      }
    }
    logLifecycle(
        "deprovision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  @Override
  public String snapshot(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("snapshot", req, "START", 0L, null);

    InstanceHandle instance = requireShellInstance(req);
    int dbIndex = lookupDbIndex(req.resourceName());
    String ref = SNAPSHOT_REF_PREFIX + UUID.randomUUID();

    Map<String, KeySnapshot> data = new HashMap<>();
    long totalBytes = 0L;

    try (Jedis jedis = jedisFactory.apply(instance)) {
      jedis.select(dbIndex);
      String cursor = ScanParams.SCAN_POINTER_START;
      ScanParams params = new ScanParams().count(1000);
      do {
        ScanResult<String> page = jedis.scan(cursor, params);
        for (String key : page.getResult()) {
          byte[] dumped = jedis.dump(key);
          if (dumped != null) {

            long pttl = jedis.pttl(key);
            long ttlMillis = pttl < 0 ? -1L : pttl;
            data.put(key, new KeySnapshot(dumped, ttlMillis));

            totalBytes += (long) key.getBytes(StandardCharsets.UTF_8).length + dumped.length;
            if (totalBytes > properties.getSnapshotMaxBytes()) {
              throw new InternalErrorException(
                  SlotErrorCode.SNAPSHOT_FAILED,
                  "redis snapshot exceeds memory limit "
                      + properties.getSnapshotMaxBytes()
                      + " bytes (dbIndex="
                      + dbIndex
                      + ", already read "
                      + totalBytes
                      + " bytes) — not silently truncated; raise"
                      + " kailash.plugin.redis.snapshot-max-bytes or reduce data");
            }
          }
        }
        cursor = page.getCursor();
      } while (!"0".equals(cursor));

      snapshotStore.save(ref, RedisSnapshotCodec.encode(data));
      if (log.isDebugEnabled()) {
        log.debug(
            "[redis-driver] snapshot ok: slotId={}, instance={}, dbIndex={}, ref={}, keys={}, bytes={}",
            req.slotId(),
            req.instance().name(),
            dbIndex,
            ref,
            data.size(),
            totalBytes);
      }
      logLifecycle(
          "snapshot", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return ref;
    } catch (InternalErrorException iee) {
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, iee);

      log.error(
          "[redis-driver] snapshot over limit: slotId={}, instance={}, dbIndex={}",
          req.slotId(),
          req.instance().name(),
          dbIndex);
      throw iee;
    } catch (RuntimeException e) {
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error(
          "[redis-driver] snapshot failed: slotId={}, instance={}, dbIndex={}",
          req.slotId(),
          req.instance().name(),
          dbIndex,
          e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    }
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreSameNamespace", req, "START", 0L, null);
    final Map<String, KeySnapshot> data;
    try {
      data = RedisSnapshotCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "snapshot does not exist: " + snapshotRef);
    } catch (JacksonException | IllegalStateException | SnapshotStoreException e) {
      logLifecycle(
          "restoreSameNamespace",
          req,
          "FAILURE",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          e);

      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED,
          "snapshot payload corrupt or unreadable, ref=" + snapshotRef,
          e);
    }

    InstanceHandle instance = requireShellInstance(req);
    int dbIndex = lookupDbIndex(req.resourceName());
    try (Jedis jedis = jedisFactory.apply(instance)) {
      try {
        jedis.select(dbIndex);
        jedis.flushDB();
        for (Map.Entry<String, KeySnapshot> entry : data.entrySet()) {
          KeySnapshot snap = entry.getValue();

          long ttlForRestore = snap.ttlMillis() < 0 ? 0L : snap.ttlMillis();
          jedis.restore(
              entry.getKey(), ttlForRestore, snap.dump(), RestoreParams.restoreParams().replace());
        }
      } catch (RuntimeException e) {
        logLifecycle(
            "restoreSameNamespace",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);
        log.error(
            "[redis-driver] restore failed: slotId={}, instance={}, dbIndex={}, ref={}",
            req.slotId(),
            req.instance().name(),
            dbIndex,
            snapshotRef,
            e);

        flushQuietly(jedis, dbIndex, "restore", req.slotId());
        throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[redis-driver] restore ok: slotId={}, instance={}, dbIndex={}, ref={}, keys={}",
            req.slotId(),
            req.instance().name(),
            dbIndex,
            snapshotRef,
            data.size());
      }
    }
    logLifecycle(
        "restoreSameNamespace",
        req,
        "SUCCESS",
        (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
        null);
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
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
    boolean lifecycleFailed = false;
    try {
      restoreSameNamespace(req, snapshotRef);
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
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("restoreCrossNamespace", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      restoreSameNamespace(req, snapshotRef);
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
    InstanceHandle instance = requireInstance(slot);
    try (Jedis jedis = jedisFactory.apply(instance)) {
      jedis.ping();
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "UP", Instant.now());
    } catch (RuntimeException e) {
      logLifecycle(
          "probeHealth", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn("[redis-driver] probeHealth failed: slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(
          slot.slotId(), slot.status(), "PING failed: " + e.getMessage(), Instant.now());
    }
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeStats", slot, "START", 0L, null);
    InstanceHandle instance = requireInstance(slot);
    int dbIndex = lookupDbIndex(slot.resourceName());
    try (Jedis jedis = jedisFactory.apply(instance)) {
      jedis.select(dbIndex);
      long dbSize = jedis.dbSize();
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(slot.slotId(), dbSize, "0b", Map.of("dbIndex", dbIndex));
    } catch (RuntimeException e) {
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn("[redis-driver] probeStats failed: slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeLogs", req, "START", 0L, null);
    boolean lifecycleFailed = false;
    try {
      return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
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

  private static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
  }

  static HostAndPort registeredAddress(InstanceHandle instance) {
    URI uri = URI.create(instance.endpoint());
    if (!"redis".equals(uri.getScheme())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid redis instance endpoint (scheme must be redis): " + instance.endpoint());
    }
    if (uri.getHost() == null || uri.getHost().isEmpty() || uri.getPort() < 0) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid redis instance endpoint (registered form is redis://<host>:<port>): "
              + instance.endpoint());
    }
    return new HostAndPort(uri.getHost(), uri.getPort());
  }

  private InstanceHandle requireInstance(Slot slot) {
    InstanceDescriptor instance = slot.instance();
    if (instance == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return catalog.require(CATEGORY_ID, instance.name());
  }

  private static Jedis adminJedis(InstanceHandle instance) {
    SlotCredentials admin = instance.adminCredentials();

    if (admin != null && admin.password() == null) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "redis instance adminCredentials must carry password (token-only credentials not"
              + " supported): instance "
              + instance.name());
    }
    Jedis jedis = new Jedis(instance.endpoint());
    if (admin != null) {
      try {

        jedis.auth(admin.username(), admin.password());
      } catch (RuntimeException e) {

        jedis.close();
        throw e;
      }
    }
    return jedis;
  }

  private int lookupDbIndex(String resourceName) {
    if (resourceName == null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE, "Redis slot has no dbIndex (resourceName null)");
    }
    try {
      int dbIndex = Integer.parseInt(resourceName);
      if (dbIndex < 0 || dbIndex >= DB_COUNT) {
        throw new SystemException(
            SystemErrorCode.ILLEGAL_STATE, "Redis slot resourceName out of range: " + resourceName);
      }
      return dbIndex;
    } catch (NumberFormatException e) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "Redis slot resourceName parse failed: " + resourceName,
          e);
    }
  }

  private boolean aclDelUserQuietly(Jedis jedis, String aclUser, String slotId) {
    try {
      jedis.aclDelUser(aclUser);
      return true;
    } catch (RuntimeException e) {
      log.warn(
          "[redis-driver] acl DELUSER failed, slot user may remain: slotId={}, aclUser={}",
          slotId,
          aclUser,
          e);
      return false;
    }
  }

  private void flushQuietly(Jedis jedis, int dbIndex, String verb, String slotId) {
    try {
      jedis.select(dbIndex);
      jedis.flushDB();
    } catch (RuntimeException cleanupEx) {
      log.warn(
          "[redis-driver] {} self-cleanup flushDB failed, db may keep half-written data:"
              + " slotId={}, dbIndex={}",
          verb,
          slotId,
          dbIndex,
          cleanupEx);
    }
  }

  @Override
  public void prepareInstance(InstanceHandle instance) {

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
      String requestId,
      String operationId,
      String agentId,
      Long attempt,
      long durationMs,
      Throwable failure) {
    if (failure == null) {
      log.info(
          "[redis-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
          requestId,
          operationId,
          agentId,
          attempt,
          durationMs,
          outcome);
    } else {
      log.error(
          "[redis-driver] lifecycle operation={} category={} slotId={} instanceName={}"
              + " resourceName={} requestId={} operationId={} agentId={} attempt={} durationMs={} outcome={} errorType={} errorReason={}",
          operation,
          CATEGORY_ID,
          slotId,
          instanceName,
          resourceName,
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
