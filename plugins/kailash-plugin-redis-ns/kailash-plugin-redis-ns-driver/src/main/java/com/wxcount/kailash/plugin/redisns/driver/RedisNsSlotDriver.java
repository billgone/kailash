/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.redisns.RedisNsConnection;
import com.wxcount.kailash.plugin.redisns.RedisNsSeedPayload;
import com.wxcount.kailash.plugin.redisns.RedisNsSeedSpec;
import com.wxcount.kailash.redis.common.AclPersistence;
import com.wxcount.kailash.redis.common.AclRuleComposer;
import com.wxcount.kailash.redis.common.CamelliaAdminClient;
import com.wxcount.kailash.redis.common.CamelliaAdminException;
import com.wxcount.kailash.redis.common.CamelliaInstanceAttributes;
import com.wxcount.kailash.redis.common.KeySnapshot;
import com.wxcount.kailash.redis.common.RedisSnapshotCodec;
import com.wxcount.kailash.redis.common.RoutePut;
import com.wxcount.kailash.redis.common.RouteSummary;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.driver.SlotDrivers;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.InstanceTcpProbe;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.params.RestoreParams;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.params.SetParams;
import redis.clients.jedis.resps.ScanResult;
import tools.jackson.core.JacksonException;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
public class RedisNsSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "redis-ns";

  public static final String SNAPSHOT_REF_PREFIX = "redis-ns-snap-";

  private static final String ACL_USER_PREFIX = "slot-";

  private static final String PROBE_KEY_PREFIX = "kailash:probe:";

  private static final int SCAN_COUNT = 1000;

  private static final int PROXY_PROBE_TIMEOUT_MS = 2000;

  private static final int DELETE_BATCH_SIZE = 500;

  public static String aclUserName(String slotId) {
    return ACL_USER_PREFIX + slotId;
  }

  private final InstanceCatalog catalog;

  private final Function<InstanceHandle, Jedis> adminJedisFactory;

  private final Function<InstanceHandle, CamelliaAdminClient> adminClientFactory;

  private final Function<String, Jedis> proxyJedisFactory;

  private final SnapshotStore snapshotStore;

  private final RedisNsPluginProperties properties;

  public RedisNsSlotDriver(
      InstanceCatalog catalog, SnapshotStore snapshotStore, RedisNsPluginProperties properties) {
    this(
        catalog,
        snapshotStore,
        properties,
        RedisNsSlotDriver::adminJedis,
        RedisNsSlotDriver::camelliaAdminClient,
        endpoint -> new Jedis(endpoint));
  }

  public RedisNsSlotDriver(
      InstanceCatalog catalog,
      SnapshotStore snapshotStore,
      RedisNsPluginProperties properties,
      Function<InstanceHandle, Jedis> adminJedisFactory,
      Function<InstanceHandle, CamelliaAdminClient> adminClientFactory,
      Function<String, Jedis> proxyJedisFactory) {
    this.catalog = catalog;
    this.snapshotStore = snapshotStore;
    this.properties = properties;
    this.adminJedisFactory = adminJedisFactory;
    this.adminClientFactory = adminClientFactory;
    this.proxyJedisFactory = proxyJedisFactory;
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
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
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
    return true;
  }

  @Override
  public boolean supportsAgent() {
    return false;
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {

    InstanceHealth proxyPoint = InstanceTcpProbe.probe(instance.endpoint(), PROXY_PROBE_TIMEOUT_MS);
    if (!proxyPoint.up()) {
      log.warn(
          "[redis-ns-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          proxyPoint.detail());
      return InstanceHealth.down("proxy port unreachable: " + proxyPoint.detail());
    }

    try (Jedis jedis = adminJedisFactory.apply(instance)) {
      jedis.ping();
      return InstanceHealth.up("proxy port ok, backend PING ok");
    } catch (BadRequestException e) {

      throw e;
    } catch (RuntimeException e) {

      log.warn(
          "[redis-ns-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("backend PING failed: " + e.getMessage());
    }
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("acquire", req, "START", 0L, null);
    ShellSpec spec = req.spec();

    if (spec.requestedCredentials() != null) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "redis-ns driver does not support credential groups (requestedCredentials); supported"
              + " by the minio, postgresql, elasticsearch, mysql and rabbitmq drivers");
    }
    if (spec.precreateResource() != null) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "redis-ns driver does not support precreateResource override (prefix-domain isolation,"
              + " no resource entity to create)");
    }
    InstanceHandle instance = requireShellInstance(req);

    HostAndPort address = registeredAddress(instance);
    String aclUser = aclUserName(req.slotId());
    String prefix = AclRuleComposer.slotPrefix(req.slotId());

    String backendUrl = backendUrl(instance);
    String slotPassword = null;

    try (CamelliaAdminClient adminClient = adminClientFactory.apply(instance);
        Jedis jedis = adminJedisFactory.apply(instance)) {
      try {

        clearPrefixDomain(jedis, prefix);
        slotPassword = jedis.aclGenPass();
        jedis.aclSetUser(aclUser, nsAclRules(slotPassword, prefix));

        AclPersistence.saveIfPersisting(jedis, instance.attributes());
        SlotCredentials slotCredentials = new SlotCredentials(aclUser, slotPassword, null);
        try {

          adminClient.putRoute(
              req.slotId(), new RoutePut(backendUrl, 0, aclUser, slotPassword, null, null));
          probeThroughRoute(
              jedis, adminClient, req.slotId(), prefix, instance.endpoint(), slotCredentials);
        } catch (RuntimeException routeStepFailed) {
          logLifecycle(
              "acquire",
              req,
              "FAILURE",
              (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
              routeStepFailed);

          deleteRouteQuietly(adminClient, req.slotId(), "acquire route/probe");
          throw routeStepFailed;
        }
        if (log.isDebugEnabled()) {
          log.debug(
              "[redis-ns-driver] acquire ok: slotId={}, instance={}, aclUser={}",
              req.slotId(),
              instance.name(),
              aclUser);
        }

        logLifecycle(
            "acquire",
            req,
            req.slotId(),
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
        return new AcquireResult(
            slotCredentials,
            req.slotId(),
            new RedisNsConnection("redis", address.getHost(), address.getPort()));
      } catch (RuntimeException e) {
        logLifecycle(
            "acquire", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        log.error(
            "[redis-ns-driver] acquire failed: slotId={}, instance={}",
            req.slotId(),
            instance.name(),
            e);
        if (slotPassword != null) {

          aclDelUserQuietly(jedis, aclUser, req.slotId());
          aclSaveQuietly(jedis, instance, req.slotId());
        }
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
    if (!(payload instanceof RedisNsSeedPayload nsSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be RedisNsSeedPayload for redis-ns, got: "
              + payload.getClass().getName());
    }
    if (nsSeed.entries().isEmpty()) {
      logLifecycle(
          "provision", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return;
    }

    RedisNsConnection connection = (RedisNsConnection) req.connection();
    try (Jedis jedis = new Jedis(connection.host(), connection.port())) {
      SlotCredentials cred = req.slotCredentials();
      jedis.auth(cred.username(), cred.password());
      for (RedisNsSeedSpec.SeedEntry entry : nsSeed.entries()) {
        byte[] keyBytes = entry.key().getBytes(StandardCharsets.UTF_8);

        if (entry.ttlSeconds() != null) {
          jedis.set(keyBytes, entry.value(), SetParams.setParams().ex(entry.ttlSeconds()));
        } else {
          jedis.set(keyBytes, entry.value());
        }
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[redis-ns-driver] provision ok: slotId={}, entries={}, path=proxy",
            req.slotId(),
            nsSeed.entries().size());
      }
    } catch (RuntimeException e) {
      logLifecycle(
          "provision", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error("[redis-ns-driver] provision failed: slotId={}", req.slotId(), e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("deprovision", req, "START", 0L, null);
    InstanceHandle instance = requireShellInstance(req);

    registeredAddress(instance);
    String aclUser = aclUserName(req.slotId());
    String prefix = AclRuleComposer.slotPrefix(req.slotId());

    try (CamelliaAdminClient adminClient = adminClientFactory.apply(instance)) {

      List<RuntimeException> softFailures = new ArrayList<>(2);
      boolean routeDeleted;
      try {
        adminClient.deleteRoute(req.slotId());
        routeDeleted = true;
      } catch (RuntimeException e) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);
        log.warn(
            "[redis-ns-driver] deprovision deleteRoute failed (rethrow after backend cleanup):"
                + " slotId={}",
            req.slotId(),
            e);
        softFailures.add(e);
        routeDeleted = false;
      }

      try (Jedis jedis = adminJedisFactory.apply(instance)) {
        boolean aclRemoved = aclDelUserQuietly(jedis, aclUser, req.slotId());
        if (!aclRemoved) {

          softFailures.add(
              new IllegalStateException(
                  "acl DELUSER failed, slot user may remain: slotId="
                      + req.slotId()
                      + ", aclUser="
                      + aclUser));
        }

        AclPersistence.saveIfPersisting(jedis, instance.attributes());
        int cleared = clearPrefixDomain(jedis, prefix);
        if (log.isDebugEnabled()) {
          log.debug(
              "[redis-ns-driver] deprovision backend cleanup done: slotId={}, instance={}, aclUser={},"
                  + " aclRemoved={}, keysCleared={}, routeDeleted={}",
              req.slotId(),
              instance.name(),
              aclUser,
              aclRemoved,
              cleared,
              routeDeleted);
        }
      } catch (RuntimeException e) {
        logLifecycle(
            "deprovision",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);
        log.error(
            "[redis-ns-driver] deprovision backend cleanup failed: slotId={}, instance={}",
            req.slotId(),
            instance.name(),
            e);
        throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
      }
      if (!softFailures.isEmpty()) {
        throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, softFailures.get(0));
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
    String prefix = AclRuleComposer.slotPrefix(req.slotId());
    String ref = SNAPSHOT_REF_PREFIX + UUID.randomUUID();

    Map<String, KeySnapshot> data = new HashMap<>();
    long totalBytes = 0L;

    try (Jedis jedis = adminJedisFactory.apply(instance)) {
      ScanParams params = new ScanParams().match(prefix + "*").count(SCAN_COUNT);
      String cursor = ScanParams.SCAN_POINTER_START;
      do {
        ScanResult<String> page = jedis.scan(cursor, params);
        for (String physicalKey : page.getResult()) {

          String logicalKey = logicalKey(prefix, physicalKey);
          byte[] dumped = jedis.dump(physicalKey);
          if (dumped != null) {

            long pttl = jedis.pttl(physicalKey);
            if (pttl == -2) {
              if (log.isDebugEnabled()) {
                log.debug(
                    "[redis-ns-driver] snapshot skips key expired after DUMP: prefix={}, key={}",
                    prefix,
                    physicalKey);
              }
              continue;
            }
            long ttlMillis = pttl == -1 ? -1L : pttl;
            data.put(logicalKey, new KeySnapshot(dumped, ttlMillis));

            totalBytes += (long) logicalKey.getBytes(StandardCharsets.UTF_8).length + dumped.length;
            if (totalBytes > properties.getSnapshotMaxBytes()) {
              throw new InternalErrorException(
                  SlotErrorCode.SNAPSHOT_FAILED,
                  "redis-ns snapshot exceeds memory limit "
                      + properties.getSnapshotMaxBytes()
                      + " bytes (prefix="
                      + prefix
                      + ", already read "
                      + totalBytes
                      + " bytes) — not silently truncated; raise"
                      + " kailash.plugin.redis-ns.snapshot-max-bytes or reduce data");
            }
          }
        }
        cursor = page.getCursor();
      } while (!"0".equals(cursor));

      snapshotStore.save(ref, RedisSnapshotCodec.encode(data));
      if (log.isDebugEnabled()) {
        log.debug(
            "[redis-ns-driver] snapshot ok: slotId={}, instance={}, prefix={}, ref={}, keys={},"
                + " bytes={}",
            req.slotId(),
            instance.name(),
            prefix,
            ref,
            data.size(),
            totalBytes);
      }
      logLifecycle(
          "snapshot", req, "SUCCESS", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, null);
      return ref;
    } catch (InternalErrorException e) {
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);

      throw e;
    } catch (RuntimeException e) {
      logLifecycle(
          "snapshot", req, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.error(
          "[redis-ns-driver] snapshot failed: slotId={}, instance={}, prefix={}",
          req.slotId(),
          instance.name(),
          prefix,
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
    String prefix = AclRuleComposer.slotPrefix(req.slotId());
    try (Jedis jedis = adminJedisFactory.apply(instance)) {
      try {
        clearPrefixDomain(jedis, prefix);
        for (Map.Entry<String, KeySnapshot> entry : data.entrySet()) {
          KeySnapshot snap = entry.getValue();
          if (snap.ttlMillis() == 0) {

            log.warn(
                "[redis-ns-driver] restore skips key with zero remaining TTL: prefix={}, key={}",
                prefix,
                entry.getKey());
            continue;
          }

          long ttlForRestore = snap.ttlMillis() < 0 ? 0L : snap.ttlMillis();
          jedis.restore(
              prefix + entry.getKey(),
              ttlForRestore,
              snap.dump(),
              RestoreParams.restoreParams().replace());
        }
      } catch (RuntimeException e) {
        logLifecycle(
            "restoreSameNamespace",
            req,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);
        log.error(
            "[redis-ns-driver] restore failed: slotId={}, instance={}, prefix={}, ref={}",
            req.slotId(),
            instance.name(),
            prefix,
            snapshotRef,
            e);

        clearPrefixDomainQuietly(jedis, prefix, "restore", req.slotId());
        throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
      }
      if (log.isDebugEnabled()) {
        log.debug(
            "[redis-ns-driver] restore ok: slotId={}, instance={}, prefix={}, ref={}, keys={}",
            req.slotId(),
            instance.name(),
            prefix,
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
    SlotCredentials cred = slot.credentials();
    if (cred == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no credentials (data corruption)");
    }
    if (slot.connection() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no connection (proxy address missing)");
    }
    RedisNsConnection connection = (RedisNsConnection) slot.connection();
    try (Jedis jedis = new Jedis(connection.host(), connection.port())) {
      jedis.auth(cred.username(), cred.password());
      String probeKey = PROBE_KEY_PREFIX + UUID.randomUUID();
      jedis.set(probeKey, "kailash");
      try {
        jedis.del(probeKey);
      } catch (RuntimeException delFailure) {
        logLifecycle(
            "probeHealth",
            slot,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            delFailure);

        log.warn(
            "[redis-ns-driver] probe DEL failed, probe key may remain until slot teardown:"
                + " slotId={}, key={}",
            slot.slotId(),
            probeKey,
            delFailure);
      }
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
      log.warn("[redis-ns-driver] probeHealth failed: slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeHealth",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.HealthProbe(
          slot.slotId(), slot.status(), "proxy probe failed: " + e.getMessage(), Instant.now());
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

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("probeStats", slot, "START", 0L, null);
    InstanceHandle instance = requireInstance(slot);
    String prefix = AclRuleComposer.slotPrefix(slot.slotId());
    try (Jedis jedis = adminJedisFactory.apply(instance)) {
      long count = 0L;
      ScanParams params = new ScanParams().match(prefix + "*").count(SCAN_COUNT);
      String cursor = ScanParams.SCAN_POINTER_START;
      do {
        ScanResult<String> page = jedis.scan(cursor, params);
        count += page.getResult().size();
        cursor = page.getCursor();
      } while (!"0".equals(cursor));
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(slot.slotId(), count, "0b", Map.of("prefix", prefix));
    } catch (RuntimeException e) {
      logLifecycle(
          "probeStats", slot, "FAILURE", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      log.warn("[redis-ns-driver] probeStats failed: slotId={}", slot.slotId(), e);
      logLifecycle(
          "probeStats",
          slot,
          "SUCCESS",
          (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
          null);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    }
  }

  private Set<String> appearedDuringRound(
      InstanceHandle instance,
      Set<String> routeIdsAtRecheck,
      Map<String, RouteSummary> startRouteBySlotId,
      Set<String> usersAtRecheck,
      List<String> aclUsersAtRoundStart,
      Set<String> activeSlotIds) {

    Set<String> appearedDuringRound = new HashSet<>();
    for (String slotId : routeIdsAtRecheck) {
      if (!startRouteBySlotId.containsKey(slotId)) {
        appearedDuringRound.add(slotId);
      }
    }
    for (String user : usersAtRecheck) {
      if (user.startsWith(ACL_USER_PREFIX)
          && !aclUsersAtRoundStart.contains(user)
          && !activeSlotIds.contains(user.substring(ACL_USER_PREFIX.length()))) {
        appearedDuringRound.add(user.substring(ACL_USER_PREFIX.length()));
      }
    }
    if (!appearedDuringRound.isEmpty() && log.isDebugEnabled()) {

      log.debug(
          "[redis-ns-driver] reconcile deferred slots appeared mid-round (fresh acquire or late"
              + " dispatch window, re-judged next round): instance={}, slotIds={}",
          instance.name(),
          appearedDuringRound);
    }
    return appearedDuringRound;
  }

  private InternalErrorException unreadableRoutes(
      InstanceHandle instance, String phase, long durationMs, CamelliaAdminException cause) {
    logLifecycle("reconcile", instance, "FAILURE", durationMs, cause);
    String detail = "recheck".equals(phase) ? " on pre-delete re-check" : "";
    return new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "reconcile aborted: camellia route list unreadable"
            + detail
            + " (instance="
            + instance.name()
            + "): "
            + cause.getMessage(),
        cause);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  @Override
  public ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    long lifecycleStartedAt = System.nanoTime();
    logLifecycle("reconcile", instance, "START", 0L, null);

    try (CamelliaAdminClient adminClient = adminClientFactory.apply(instance)) {

      final List<RouteSummary> routesAtRoundStart;
      try {
        routesAtRoundStart = adminClient.getRoutes();
      } catch (CamelliaAdminException e) {

        throw unreadableRoutes(
            instance, "initial", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
      }
      try (Jedis jedis = adminJedisFactory.apply(instance)) {
        List<String> aclUsersAtRoundStart = jedis.aclUsers();
        Set<String> activeSlotIds =
            slots.stream().map(Slot::slotId).collect(Collectors.toUnmodifiableSet());
        Map<String, RouteSummary> startRouteBySlotId = new HashMap<>();
        for (RouteSummary route : routesAtRoundStart) {
          startRouteBySlotId.put(route.slotId(), route);
        }

        Set<String> missing = new LinkedHashSet<>();
        for (String slotId : activeSlotIds) {
          RouteSummary route = startRouteBySlotId.get(slotId);
          if (route == null
              || !route.loaded()
              || !aclUsersAtRoundStart.contains(aclUserName(slotId))) {
            missing.add(slotId);
          }
        }

        final List<RouteSummary> routesAtRecheck;
        try {
          routesAtRecheck = adminClient.getRoutes();
        } catch (CamelliaAdminException e) {

          throw unreadableRoutes(
              instance, "recheck", (System.nanoTime() - lifecycleStartedAt) / 1_000_000L, e);
        }
        Set<String> routeIdsAtRecheck =
            routesAtRecheck.stream().map(RouteSummary::slotId).collect(Collectors.toSet());
        Set<String> usersAtRecheck = new HashSet<>(jedis.aclUsers());

        Set<String> appearedDuringRound =
            appearedDuringRound(
                instance,
                routeIdsAtRecheck,
                startRouteBySlotId,
                usersAtRecheck,
                aclUsersAtRoundStart,
                activeSlotIds);

        List<String> confirmedOrphanRouteIds =
            routesAtRoundStart.stream()
                .map(RouteSummary::slotId)
                .filter(routeIdsAtRecheck::contains)
                .filter(id -> !activeSlotIds.contains(id))
                .filter(id -> !appearedDuringRound.contains(id))
                .toList();
        List<String> confirmedOrphanAclUsers =
            aclUsersAtRoundStart.stream()
                .filter(usersAtRecheck::contains)
                .filter(user -> user.startsWith(ACL_USER_PREFIX))
                .filter(
                    user -> {
                      String slotId = user.substring(ACL_USER_PREFIX.length());
                      return !activeSlotIds.contains(slotId)
                          && !appearedDuringRound.contains(slotId);
                    })
                .toList();

        Set<String> orphanSlotIds = new LinkedHashSet<>(confirmedOrphanRouteIds);
        for (String user : confirmedOrphanAclUsers) {
          orphanSlotIds.add(user.substring(ACL_USER_PREFIX.length()));
        }
        for (String slotId : orphanSlotIds) {
          int cleared = clearPrefixDomain(jedis, AclRuleComposer.slotPrefix(slotId));
          if (log.isDebugEnabled()) {
            log.debug(
                "[redis-ns-driver] reconcile cleared orphan prefix domain: instance={}, slotId={},"
                    + " keysCleared={}",
                instance.name(),
                slotId,
                cleared);
          }
        }

        Set<String> deletedRouteSlotIds = new LinkedHashSet<>();
        for (String slotId : confirmedOrphanRouteIds) {
          adminClient.deleteRoute(slotId);
          deletedRouteSlotIds.add(slotId);
        }
        Set<String> deletedAclUsernames = new LinkedHashSet<>();
        for (String user : confirmedOrphanAclUsers) {
          jedis.aclDelUser(user);
          deletedAclUsernames.add(user);
        }

        if (!deletedAclUsernames.isEmpty()) {
          AclPersistence.saveIfPersisting(jedis, instance.attributes());
        }
        if (log.isDebugEnabled()) {
          log.debug(
              "[redis-ns-driver] reconcile ok: instance={}, activeSlots={}, missing={},"
                  + " orphanRoutesDeleted={}, orphanAclUsersDeleted={}, deferredMidRound={}",
              instance.name(),
              activeSlotIds.size(),
              missing.size(),
              deletedRouteSlotIds.size(),
              deletedAclUsernames.size(),
              appearedDuringRound.size());
        }

        logLifecycle(
            "reconcile",
            instance,
            "SUCCESS",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            null);
        return new ReconcileResult(missing, deletedRouteSlotIds, deletedAclUsernames, false);
      } catch (RuntimeException e) {
        logLifecycle(
            "reconcile",
            instance,
            "FAILURE",
            (System.nanoTime() - lifecycleStartedAt) / 1_000_000L,
            e);

        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE,
            "reconcile cleanup failed midway (instance=" + instance.name() + "): " + e.getMessage(),
            e);
      }
    }
  }

  static String[] nsAclRules(String slotPassword, String prefix) {
    List<String> rules = new ArrayList<>(AclRuleComposer.SHARED_BASE.size() + 15);
    rules.add("on");
    rules.add(">" + slotPassword);
    rules.add("~" + prefix + "*");
    rules.add("+@all");
    rules.addAll(AclRuleComposer.compose(CATEGORY_ID));
    rules.add("&" + prefix + "*");
    return rules.toArray(String[]::new);
  }

  private static int clearPrefixDomain(Jedis jedis, String prefix) {
    int cleared = 0;
    List<String> batch = new ArrayList<>(DELETE_BATCH_SIZE);
    ScanParams params = new ScanParams().match(prefix + "*").count(SCAN_COUNT);
    String cursor = ScanParams.SCAN_POINTER_START;
    do {
      ScanResult<String> page = jedis.scan(cursor, params);
      for (String key : page.getResult()) {
        batch.add(key);
        if (batch.size() == DELETE_BATCH_SIZE) {
          jedis.del(batch.toArray(new String[0]));
          cleared += DELETE_BATCH_SIZE;
          batch.clear();
        }
      }
      cursor = page.getCursor();
    } while (!"0".equals(cursor));
    if (!batch.isEmpty()) {
      jedis.del(batch.toArray(new String[0]));
      cleared += batch.size();
    }
    return cleared;
  }

  private static void clearPrefixDomainQuietly(
      Jedis jedis, String prefix, String verb, String slotId) {
    try {
      clearPrefixDomain(jedis, prefix);
    } catch (RuntimeException cleanupEx) {
      log.warn(
          "[redis-ns-driver] {} self-cleanup prefix clear failed, domain may keep half-written"
              + " data: slotId={}, prefix={}",
          verb,
          slotId,
          prefix,
          cleanupEx);
    }
  }

  private static String logicalKey(String prefix, String physicalKey) {
    if (!physicalKey.startsWith(prefix)) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "scan returned key outside the slot prefix domain (corrupt MATCH contract): "
              + physicalKey);
    }
    return physicalKey.substring(prefix.length());
  }

  private void probeThroughRoute(
      Jedis jedis,
      CamelliaAdminClient adminClient,
      String slotId,
      String prefix,
      String proxyEndpoint,
      SlotCredentials slotCredentials) {
    String logicalKey = PROBE_KEY_PREFIX + UUID.randomUUID();
    String physicalKey = prefix + logicalKey;
    String value = UUID.randomUUID().toString();
    RuntimeException primary = null;
    RuntimeException probeKeyDelFailure = null;
    try {
      jedis.set(physicalKey, value);

      adminClient.validate(slotId, physicalKey, value);

      try (Jedis proxyJedis = proxyJedisFactory.apply(proxyEndpoint)) {
        proxyJedis.auth(slotCredentials.username(), slotCredentials.password());
        String readBack = proxyJedis.get(logicalKey);
        if (!value.equals(readBack)) {

          throw new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "probe value not visible through proxy data plane (converter/route broken): slotId="
                  + slotId
                  + ", logicalKey="
                  + logicalKey
                  + ", readBack="
                  + readBack);
        }
      }
    } catch (RuntimeException probeFailure) {
      primary = probeFailure;
      throw probeFailure;
    } finally {
      try {
        jedis.del(physicalKey);
      } catch (RuntimeException delFailure) {
        if (primary == null) {

          probeKeyDelFailure = delFailure;
        } else {

          primary.addSuppressed(delFailure);
          log.warn(
              "[redis-ns-driver] probe key DEL failed after prior probe failure (suppressed):"
                  + " slotId={}, key={}",
              slotId,
              physicalKey,
              delFailure);
        }
      }
    }
    if (probeKeyDelFailure != null) {

      throw probeKeyDelFailure;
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
          "invalid redis-ns instance endpoint (scheme must be redis): " + instance.endpoint());
    }
    if (uri.getHost() == null || uri.getHost().isEmpty() || uri.getPort() < 0) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid redis-ns instance endpoint (registered form is redis://<host>:<port>): "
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

  public static Jedis adminJedis(InstanceHandle instance) {
    String backendUrl = backendUrl(instance);
    SlotCredentials admin = instance.adminCredentials();
    if (admin == null || admin.password() == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "redis-ns instance adminCredentials must carry username+password (ACL-protected"
              + " backend): instance "
              + instance.name());
    }
    Jedis jedis = new Jedis(backendUrl);
    try {

      jedis.auth(admin.username(), admin.password());
    } catch (RuntimeException e) {

      jedis.close();
      throw e;
    }
    return jedis;
  }

  public static CamelliaAdminClient camelliaAdminClient(InstanceHandle instance) {
    return new CamelliaAdminClient(
        requiredAttribute(instance, CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL),
        requiredAttribute(instance, CamelliaInstanceAttributes.CAMELLIA_ADMIN_API_KEY));
  }

  private static String backendUrl(InstanceHandle instance) {
    return requiredAttribute(instance, CamelliaInstanceAttributes.BACKEND_URL);
  }

  private static String requiredAttribute(InstanceHandle instance, String key) {
    String value = instance.attributes().get(key);
    if (value == null || value.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "redis-ns instance '"
              + instance.name()
              + "' is missing required attribute '"
              + key
              + "' (registration must carry backend + camellia admin addresses, spec §5.3)");
    }
    return value;
  }

  private static boolean aclDelUserQuietly(Jedis jedis, String aclUser, String slotId) {
    try {
      jedis.aclDelUser(aclUser);
      return true;
    } catch (RuntimeException e) {
      log.warn(
          "[redis-ns-driver] acl DELUSER failed, slot user may remain: slotId={}, aclUser={}",
          slotId,
          aclUser,
          e);
      return false;
    }
  }

  private static void aclSaveQuietly(Jedis jedis, InstanceHandle instance, String slotId) {
    try {
      AclPersistence.saveIfPersisting(jedis, instance.attributes());
    } catch (RuntimeException e) {
      log.warn(
          "[redis-ns-driver] ACL SAVE after cleanup failed, aclfile may keep stale user:"
              + " slotId={}",
          slotId,
          e);
    }
  }

  private static void deleteRouteQuietly(
      CamelliaAdminClient adminClient, String slotId, String verb) {
    try {
      adminClient.deleteRoute(slotId);
    } catch (RuntimeException e) {
      log.warn(
          "[redis-ns-driver] {} deleteRoute cleanup failed, orphan route may remain: slotId={}",
          verb,
          slotId,
          e);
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

  private void logLifecycle(
      String operation,
      InstanceHandle instance,
      String outcome,
      long durationMs,
      Throwable failure) {
    logLifecycle(
        operation,
        outcome,
        null,
        instance.name(),
        null,
        null,
        null,
        null,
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
          "[redis-ns-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
          "[redis-ns-driver] lifecycle operation={} category={} slotId={} instanceName={}"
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
