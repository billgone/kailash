/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.redispinned.RedisPinnedConnection;
import com.wxcount.kailash.plugin.redispinned.RedisPinnedSeedPayload;
import com.wxcount.kailash.plugin.redispinned.RedisPinnedSeedSpec;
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
import java.util.stream.IntStream;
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
public class RedisPinnedSlotDriver implements SlotDriver {

  static final String CATEGORY_ID = "redis-pinned";

  public static final int DB_COUNT = 16;

  public static final String SNAPSHOT_REF_PREFIX = "redis-pinned-snap-";

  public static final String HELPER_USERNAME = "kailash-db-mover";

  private static final int PROXY_PROBE_TIMEOUT_MS = 2000;

  private static final String ACQUIRE_PROBE_KEY_PREFIX = "kailash:acquire-probe:";

  private static final String HEALTH_PROBE_KEY_PREFIX = "kailash:health-probe:";

  public static String aclUserName(String slotId) {
    return "slot-" + slotId;
  }

  static String[] helperAclRules(String helperPassword) {
    return new String[] {
      "reset", "on", ">" + helperPassword, "resetkeys", "resetchannels", "+select", "+ping"
    };
  }

  static String[] slotAclRules(String slotId, String slotPassword) {
    List<String> deny = AclRuleComposer.compose(CATEGORY_ID);
    List<String> rules = new ArrayList<>(4 + deny.size() + 1);
    rules.add("on");
    rules.add(">" + slotPassword);
    rules.add("~*");
    rules.add("+@all");
    rules.addAll(deny);
    rules.add("&" + AclRuleComposer.slotPrefix(slotId) + "*");
    return rules.toArray(String[]::new);
  }

  private final InstanceCatalog catalog;

  private final Function<InstanceHandle, Jedis> jedisFactory;

  private final Function<InstanceHandle, CamelliaAdminClient> adminClientFactory;

  private final SnapshotStore snapshotStore;

  private final RedisPinnedPluginProperties properties;

  public RedisPinnedSlotDriver(
      InstanceCatalog catalog,
      SnapshotStore snapshotStore,
      RedisPinnedPluginProperties properties) {
    this(
        catalog,
        snapshotStore,
        properties,
        RedisPinnedSlotDriver::adminJedis,
        RedisPinnedSlotDriver::camelliaClient);
  }

  public RedisPinnedSlotDriver(
      InstanceCatalog catalog,
      SnapshotStore snapshotStore,
      RedisPinnedPluginProperties properties,
      Function<InstanceHandle, Jedis> jedisFactory,
      Function<InstanceHandle, CamelliaAdminClient> adminClientFactory) {
    this.catalog = catalog;
    this.snapshotStore = snapshotStore;
    this.properties = properties;
    this.jedisFactory = jedisFactory;
    this.adminClientFactory = adminClientFactory;
  }

  @Override
  public String categoryId() {
    return CATEGORY_ID;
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
  public int maxCapacity() {
    return DB_COUNT;
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    Set<Integer> used =
        existingResourceNames.stream().map(Integer::parseInt).collect(Collectors.toSet());
    return IntStream.range(0, DB_COUNT).filter(i -> !used.contains(i)).findFirst();
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    ShellSpec spec = req.spec();

    if (spec.requestedCredentials() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "redis-pinned driver does not support credential groups (requestedCredentials); route-"
              + "based category with per-slot ACL users only");
    }
    if (spec.precreateResource() != null) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "redis-pinned driver does not support precreateResource override (shared backend with"
              + " db index isolation, no resource entity to create)");
    }
    InstanceHandle instance = requireShellInstance(req);

    HostAndPort address = registeredAddress(instance);
    int dbIndex = lookupDbIndex(req.resourceName());

    String helperPassword = requiredAttr(instance, CamelliaInstanceAttributes.HELPER_PASSWORD);
    String backendUrl = requiredAttr(instance, CamelliaInstanceAttributes.BACKEND_URL);
    String aclUser = aclUserName(req.slotId());
    String slotPassword = null;

    try (CamelliaAdminClient adminClient = newAdminClient(instance);
        Jedis jedis = jedisFactory.apply(instance)) {
      try {

        jedis.aclSetUser(HELPER_USERNAME, helperAclRules(helperPassword));
        AclPersistence.saveIfPersisting(jedis, instance.attributes());

        jedis.select(dbIndex);
        jedis.flushDB();

        slotPassword = jedis.aclGenPass();
        jedis.aclSetUser(aclUser, slotAclRules(req.slotId(), slotPassword));
        AclPersistence.saveIfPersisting(jedis, instance.attributes());

        adminClient.putRoute(
            req.slotId(),
            new RoutePut(
                backendUrl, dbIndex, aclUser, slotPassword, HELPER_USERNAME, helperPassword));

        String probeKey = ACQUIRE_PROBE_KEY_PREFIX + UUID.randomUUID();
        String probeValue = UUID.randomUUID().toString();
        jedis.set(probeKey, probeValue);
        adminClient.validate(req.slotId(), probeKey, probeValue);
        jedis.del(probeKey);

        log.info(
            "[redis-pinned-driver] acquire ok: slotId={}, instance={}, dbIndex={}, aclUser={}",
            req.slotId(),
            instance.name(),
            dbIndex,
            aclUser);

        return new AcquireResult(
            new SlotCredentials(aclUser, slotPassword, null),
            String.valueOf(dbIndex),
            new RedisPinnedConnection("redis", address.getHost(), address.getPort(), dbIndex));
      } catch (RuntimeException e) {
        log.error(
            "[redis-pinned-driver] acquire failed: slotId={}, instance={}, dbIndex={}",
            req.slotId(),
            instance.name(),
            dbIndex,
            e);

        deleteRouteQuietly(adminClient, req.slotId());
        if (slotPassword != null) {
          aclDelUserQuietly(jedis, aclUser, req.slotId());
          aclSaveQuietly(jedis, instance, req.slotId());
        }
        flushQuietly(jedis, dbIndex, "acquire", req.slotId());
        throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
      }
    }
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {
    if (payload == null) {
      return;
    }
    if (!(payload instanceof RedisPinnedSeedPayload pinnedSeed)) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "SeedPayload must be RedisPinnedSeedPayload for redis-pinned, got: "
              + payload.getClass().getName());
    }
    if (pinnedSeed.entries().isEmpty()) {
      return;
    }

    RedisPinnedConnection connection = (RedisPinnedConnection) req.connection();
    try (Jedis jedis = new Jedis(connection.host(), connection.port())) {
      SlotCredentials cred = req.slotCredentials();

      jedis.auth(cred.username(), cred.password());
      for (RedisPinnedSeedSpec.SeedEntry entry : pinnedSeed.entries()) {
        byte[] keyBytes = entry.key().getBytes(StandardCharsets.UTF_8);
        if (entry.ttlSeconds() != null) {
          jedis.set(keyBytes, entry.value(), SetParams.setParams().ex(entry.ttlSeconds()));
        } else {
          jedis.set(keyBytes, entry.value());
        }
      }
      log.info(
          "[redis-pinned-driver] provision ok: slotId={}, entries={}, path=proxy/via-route",
          req.slotId(),
          pinnedSeed.entries().size());
    } catch (RuntimeException e) {
      log.error("[redis-pinned-driver] provision failed: slotId={}", req.slotId(), e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  @Override
  public void deprovision(ShellRequest req) {
    InstanceHandle instance = requireShellInstance(req);
    String aclUser = aclUserName(req.slotId());

    try (CamelliaAdminClient adminClient = newAdminClient(instance)) {
      int dbIndex;
      try {
        dbIndex = lookupDbIndex(req.resourceName());
      } catch (SystemException corrupt) {

        try (Jedis jedis = jedisFactory.apply(instance)) {
          deleteRouteQuietly(adminClient, req.slotId());
          aclDelUserQuietly(jedis, aclUser, req.slotId());

          aclSaveQuietly(jedis, instance, req.slotId());
          log.info(
              "[redis-pinned-driver] deprovision aborted by corrupt slot row, route+user cleanup"
                  + " attempted: slotId={}",
              req.slotId());
        } catch (RuntimeException cleanupChannel) {
          log.warn(
              "[redis-pinned-driver] route/user cleanup channel also failed: slotId={}",
              req.slotId(),
              cleanupChannel);
        }
        throw corrupt;
      }
      try (Jedis jedis = jedisFactory.apply(instance)) {
        try {
          adminClient.deleteRoute(req.slotId());
          jedis.aclDelUser(aclUser);
          AclPersistence.saveIfPersisting(jedis, instance.attributes());
          jedis.select(dbIndex);
          jedis.flushDB();
          log.info(
              "[redis-pinned-driver] deprovision ok: slotId={}, instance={}, dbIndex={}",
              req.slotId(),
              instance.name(),
              dbIndex);
        } catch (RuntimeException e) {
          log.error(
              "[redis-pinned-driver] deprovision failed: slotId={}, instance={}, dbIndex={}",
              req.slotId(),
              instance.name(),
              dbIndex,
              e);
          aclDelUserQuietly(jedis, aclUser, req.slotId());

          aclSaveQuietly(jedis, instance, req.slotId());
          throw new InternalErrorException(SlotErrorCode.DEPROVISION_FAILED, e);
        }
      }
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  @Override
  public String snapshot(ShellRequest req) {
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
            if (pttl == -2) {

              if (log.isDebugEnabled()) {
                log.debug(
                    "[redis-pinned-driver] snapshot skips key expired after DUMP: dbIndex={}, key={}",
                    dbIndex,
                    key);
              }
              continue;
            }
            data.put(key, new KeySnapshot(dumped, pttl == -1 ? -1L : pttl));
            totalBytes += (long) key.getBytes(StandardCharsets.UTF_8).length + dumped.length;
            if (totalBytes > properties.getSnapshotMaxBytes()) {
              throw new InternalErrorException(
                  SlotErrorCode.SNAPSHOT_FAILED,
                  "redis-pinned snapshot exceeds memory limit "
                      + properties.getSnapshotMaxBytes()
                      + " bytes (dbIndex="
                      + dbIndex
                      + ", already read "
                      + totalBytes
                      + " bytes) — not silently truncated; raise"
                      + " kailash.plugin.redis-pinned.snapshot-max-bytes or reduce data");
            }
          }
        }
        cursor = page.getCursor();
      } while (!"0".equals(cursor));

      snapshotStore.save(ref, RedisSnapshotCodec.encode(data));
      log.info(
          "[redis-pinned-driver] snapshot ok: slotId={}, dbIndex={}, ref={}, keys={}, bytes={}",
          req.slotId(),
          dbIndex,
          ref,
          data.size(),
          totalBytes);
      return ref;
    } catch (InternalErrorException iee) {

      throw iee;
    } catch (RuntimeException e) {
      log.error(
          "[redis-pinned-driver] snapshot failed: slotId={}, dbIndex={}", req.slotId(), dbIndex, e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    }
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    final Map<String, KeySnapshot> data;
    try {
      data = RedisSnapshotCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "snapshot does not exist: " + snapshotRef);
    } catch (JacksonException | IllegalStateException | SnapshotStoreException e) {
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
          if (snap.ttlMillis() == 0) {

            log.warn(
                "[redis-pinned-driver] restore skips key with zero remaining TTL: dbIndex={},"
                    + " key={}",
                dbIndex,
                entry.getKey());
            continue;
          }
          long ttlForRestore = snap.ttlMillis() < 0 ? 0L : snap.ttlMillis();
          jedis.restore(
              entry.getKey(), ttlForRestore, snap.dump(), RestoreParams.restoreParams().replace());
        }
      } catch (RuntimeException e) {
        log.error(
            "[redis-pinned-driver] restore failed: slotId={}, dbIndex={}, ref={}",
            req.slotId(),
            dbIndex,
            snapshotRef,
            e);
        flushQuietly(jedis, dbIndex, "restore", req.slotId());
        throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
      }
      log.info(
          "[redis-pinned-driver] restore ok: slotId={}, dbIndex={}, ref={}, keys={}",
          req.slotId(),
          dbIndex,
          snapshotRef,
          data.size());
    }
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {

  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    restoreSameNamespace(req, snapshotRef);
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    InstanceHandle instance = requireInstance(slot);
    SlotCredentials creds = slot.credentials();
    if (creds == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot " + slot.slotId() + " has no slot credentials to probe through the proxy");
    }
    try (Jedis jedis = new Jedis(instance.endpoint())) {
      jedis.auth(creds.username(), creds.password());
      String probeKey = HEALTH_PROBE_KEY_PREFIX + UUID.randomUUID();
      jedis.set(probeKey, "kailash");
      try {
        jedis.del(probeKey);
      } catch (RuntimeException delFailure) {

        log.warn(
            "[redis-pinned-driver] probe DEL failed, probe key may remain until slot teardown:"
                + " slotId={}, key={}",
            slot.slotId(),
            probeKey,
            delFailure);
      }
      return new ProbeResult.HealthProbe(slot.slotId(), slot.status(), "UP", Instant.now());
    } catch (RuntimeException e) {
      log.warn("[redis-pinned-driver] probeHealth failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.HealthProbe(
          slot.slotId(),
          slot.status(),
          "SET/DEL via proxy failed: " + e.getMessage(),
          Instant.now());
    }
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    InstanceHandle instance = requireInstance(slot);
    int dbIndex = lookupDbIndex(slot.resourceName());
    try (Jedis jedis = jedisFactory.apply(instance)) {
      jedis.select(dbIndex);
      long dbSize = jedis.dbSize();
      return new ProbeResult.StatsProbe(slot.slotId(), dbSize, "0b", Map.of("dbIndex", dbIndex));
    } catch (RuntimeException e) {
      log.warn("[redis-pinned-driver] probeStats failed: slotId={}", slot.slotId(), e);
      return new ProbeResult.StatsProbe(slot.slotId(), -1, "unknown", Map.of());
    }
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    InstanceHealth proxyPoint = InstanceTcpProbe.probe(instance.endpoint(), PROXY_PROBE_TIMEOUT_MS);
    if (!proxyPoint.up()) {
      log.warn(
          "[redis-pinned-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          proxyPoint.detail());
      return InstanceHealth.down("proxy port unreachable: " + proxyPoint.detail());
    }
    try (Jedis jedis = jedisFactory.apply(instance)) {
      jedis.ping();
      return InstanceHealth.up("proxy tcp reachable + backend PING ok");
    } catch (BadRequestException e) {

      throw e;
    } catch (RuntimeException e) {
      log.warn(
          "[redis-pinned-driver] instance probe failed: instance={}, reason={}",
          instance.name(),
          e.getMessage(),
          e);
      return InstanceHealth.down("backend PING failed: " + e.getMessage());
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  @Override
  public ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    String helperPassword = requiredAttr(instance, CamelliaInstanceAttributes.HELPER_PASSWORD);

    try (CamelliaAdminClient adminClient = newAdminClient(instance)) {
      List<RouteSummary> routesAtRoundStart = readRoutes(adminClient, instance, "");
      Map<String, RouteSummary> startRouteBySlotId = new HashMap<>();
      for (RouteSummary route : routesAtRoundStart) {
        startRouteBySlotId.put(route.slotId(), route);
      }
      Set<String> liveSlotIds = slots.stream().map(Slot::slotId).collect(Collectors.toSet());

      try (Jedis jedis = jedisFactory.apply(instance)) {

        Set<String> usersAtRoundStart = new HashSet<>(jedis.aclUsers());
        boolean helperWasAbsent = !usersAtRoundStart.contains(HELPER_USERNAME);

        jedis.aclSetUser(HELPER_USERNAME, helperAclRules(helperPassword));
        AclPersistence.saveIfPersisting(jedis, instance.attributes());

        Set<String> missing =
            liveSlotIds.stream()
                .filter(
                    slotId -> {
                      RouteSummary route = startRouteBySlotId.get(slotId);
                      if (route == null || !route.loaded()) {
                        return true;
                      }
                      return !usersAtRoundStart.contains(aclUserName(slotId));
                    })
                .collect(Collectors.toSet());

        List<RouteSummary> routesAtRecheck =
            readRoutes(adminClient, instance, "on pre-delete re-check");
        Set<String> routeIdsAtRecheck =
            routesAtRecheck.stream().map(RouteSummary::slotId).collect(Collectors.toSet());
        Set<String> usersAtRecheck = new HashSet<>(jedis.aclUsers());

        Set<String> appearedDuringRound =
            appearedMidRoundSlotIds(
                instance,
                startRouteBySlotId,
                routeIdsAtRecheck,
                usersAtRoundStart,
                usersAtRecheck,
                liveSlotIds);

        List<RouteSummary> confirmedOrphanRoutes =
            routesAtRoundStart.stream()
                .filter(route -> routeIdsAtRecheck.contains(route.slotId()))
                .filter(route -> !liveSlotIds.contains(route.slotId()))
                .filter(route -> !appearedDuringRound.contains(route.slotId()))
                .toList();

        Set<String> deletedRouteSlotIds =
            deleteOrphanRoutes(
                adminClient, jedis, instance, routesAtRecheck, confirmedOrphanRoutes, slots);
        Set<String> deletedAclUsernames =
            deleteOrphanAclUsers(
                jedis,
                instance,
                usersAtRoundStart,
                usersAtRecheck,
                liveSlotIds,
                appearedDuringRound);

        log.info(
            "[redis-pinned-driver] reconcile ok: instance={}, slots={}, routes={}, missing={},"
                + " deletedRoutes={}, deletedAclUsers={}, deferredMidRound={}, helperRestored={}",
            instance.name(),
            liveSlotIds.size(),
            startRouteBySlotId.size(),
            missing.size(),
            deletedRouteSlotIds.size(),
            deletedAclUsernames.size(),
            appearedDuringRound.size(),
            helperWasAbsent);
        return new ReconcileResult(
            missing, deletedRouteSlotIds, deletedAclUsernames, helperWasAbsent);
      } catch (RuntimeException e) {

        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE,
            "reconcile cleanup failed midway (instance=" + instance.name() + "): " + e.getMessage(),
            e);
      }
    }
  }

  private List<RouteSummary> readRoutes(
      CamelliaAdminClient adminClient, InstanceHandle instance, String phase) {
    try {
      return adminClient.getRoutes();
    } catch (CamelliaAdminException e) {
      String when = phase.isEmpty() ? "" : " " + phase;
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "reconcile aborted: camellia route list unreadable"
              + when
              + " (instance="
              + instance.name()
              + "): "
              + e.getMessage(),
          e);
    }
  }

  private Set<String> appearedMidRoundSlotIds(
      InstanceHandle instance,
      Map<String, RouteSummary> startRouteBySlotId,
      Set<String> routeIdsAtRecheck,
      Set<String> usersAtRoundStart,
      Set<String> usersAtRecheck,
      Set<String> liveSlotIds) {
    Set<String> appearedDuringRound = new HashSet<>();
    for (String slotId : routeIdsAtRecheck) {
      if (!startRouteBySlotId.containsKey(slotId)) {
        appearedDuringRound.add(slotId);
      }
    }
    for (String user : usersAtRecheck) {
      if (user.startsWith("slot-")
          && !usersAtRoundStart.contains(user)
          && !liveSlotIds.contains(user.substring("slot-".length()))) {
        appearedDuringRound.add(user.substring("slot-".length()));
      }
    }
    if (!appearedDuringRound.isEmpty()) {
      log.info(
          "[redis-pinned-driver] reconcile deferred slots appeared mid-round (fresh acquire or"
              + " late dispatch window, re-judged next round): instance={}, slotIds={}",
          instance.name(),
          appearedDuringRound);
    }
    return appearedDuringRound;
  }

  private Set<String> deleteOrphanRoutes(
      CamelliaAdminClient adminClient,
      Jedis jedis,
      InstanceHandle instance,
      List<RouteSummary> routesAtRecheck,
      List<RouteSummary> confirmedOrphanRoutes,
      Collection<Slot> slots) {
    Set<String> deletedRouteSlotIds = new LinkedHashSet<>();
    if (confirmedOrphanRoutes.isEmpty()) {
      return deletedRouteSlotIds;
    }
    if (!flushOrphanRouteDbs(jedis, routesAtRecheck, confirmedOrphanRoutes, slots)) {
      log.info(
          "[redis-pinned-driver] reconcile kept orphan routes as discovery anchors (corrupt"
              + " resourceName present, orphan db flush deferred): instance={}, slotIds={}",
          instance.name(),
          confirmedOrphanRoutes.stream().map(RouteSummary::slotId).toList());
      return deletedRouteSlotIds;
    }

    for (RouteSummary route : confirmedOrphanRoutes) {
      adminClient.deleteRoute(route.slotId());
      deletedRouteSlotIds.add(route.slotId());
    }
    return deletedRouteSlotIds;
  }

  private Set<String> deleteOrphanAclUsers(
      Jedis jedis,
      InstanceHandle instance,
      Set<String> usersAtRoundStart,
      Set<String> usersAtRecheck,
      Set<String> liveSlotIds,
      Set<String> appearedDuringRound) {
    Set<String> deletedAclUsernames = new LinkedHashSet<>();
    for (String user : usersAtRoundStart) {
      if (!user.startsWith("slot-") || !usersAtRecheck.contains(user)) {
        continue;
      }
      String slotId = user.substring("slot-".length());
      if (liveSlotIds.contains(slotId) || appearedDuringRound.contains(slotId)) {
        continue;
      }
      jedis.aclDelUser(user);
      deletedAclUsernames.add(user);
    }
    if (!deletedAclUsernames.isEmpty()) {
      AclPersistence.saveIfPersisting(jedis, instance.attributes());
    }
    return deletedAclUsernames;
  }

  private boolean flushOrphanRouteDbs(
      Jedis jedis,
      List<RouteSummary> routesAtRecheck,
      List<RouteSummary> confirmedOrphanRoutes,
      Collection<Slot> slots) {
    Set<Integer> occupied = new HashSet<>();
    for (Slot slot : slots) {
      Integer db = parseDbIndex(slot == null ? null : slot.resourceName());
      if (db == null) {

        log.warn(
            "[redis-pinned-driver] reconcile corrupt resourceName present, skip orphan db flush"
                + " this round: slotId={}, resourceName={}",
            slot == null ? null : slot.slotId(),
            slot == null ? null : slot.resourceName());
        return false;
      }
      occupied.add(db);
    }

    List<String> orphanIds = confirmedOrphanRoutes.stream().map(RouteSummary::slotId).toList();
    for (RouteSummary route : routesAtRecheck) {
      if (!orphanIds.contains(route.slotId())) {
        occupied.add(route.db());
      }
    }
    for (RouteSummary orphan : confirmedOrphanRoutes) {
      int db = orphan.db();
      if (!occupied.contains(db)) {
        jedis.select(db);
        jedis.flushDB();
        log.info(
            "[redis-pinned-driver] reconcile flushed orphan route db: slotId={}, db={}",
            orphan.slotId(),
            db);
      }
    }
    return true;
  }

  private static Integer parseDbIndex(String resourceName) {
    if (resourceName == null) {
      return null;
    }
    try {
      int db = Integer.parseInt(resourceName);
      return db >= 0 && db < DB_COUNT ? db : null;
    } catch (NumberFormatException unparseable) {
      return null;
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
          "invalid redis-pinned instance endpoint (scheme must be redis): " + instance.endpoint());
    }
    if (uri.getHost() == null || uri.getHost().isEmpty() || uri.getPort() < 0) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "invalid redis-pinned instance endpoint (registered form is redis://<host>:<port>): "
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

  private static String requiredAttr(InstanceHandle instance, String key) {
    String value = instance.attributes().get(key);
    if (value == null || value.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "redis-pinned instance '"
              + instance.name()
              + "' is missing required attribute '"
              + key
              + "' (registration contract: backend url / camellia admin url / api key / helper"
              + " password)");
    }
    return value;
  }

  private static Jedis adminJedis(InstanceHandle instance) {
    String backendUrl = requiredAttr(instance, CamelliaInstanceAttributes.BACKEND_URL);
    SlotCredentials admin = instance.adminCredentials();
    if (admin == null || admin.password() == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "redis-pinned instance adminCredentials must carry username+password: instance "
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

  private static CamelliaAdminClient camelliaClient(InstanceHandle instance) {
    return new CamelliaAdminClient(
        requiredAttr(instance, CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL),
        requiredAttr(instance, CamelliaInstanceAttributes.CAMELLIA_ADMIN_API_KEY));
  }

  private CamelliaAdminClient newAdminClient(InstanceHandle instance) {
    requiredAttr(instance, CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL);
    requiredAttr(instance, CamelliaInstanceAttributes.CAMELLIA_ADMIN_API_KEY);
    return adminClientFactory.apply(instance);
  }

  private static void aclSaveQuietly(Jedis jedis, InstanceHandle instance, String slotId) {
    try {
      AclPersistence.saveIfPersisting(jedis, instance.attributes());
    } catch (RuntimeException e) {
      log.warn(
          "[redis-pinned-driver] ACL SAVE after cleanup failed, aclfile may keep stale user:"
              + " slotId={}",
          slotId,
          e);
    }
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
          "[redis-pinned-driver] acl DELUSER failed, slot user may remain: slotId={}, aclUser={}",
          slotId,
          aclUser,
          e);
      return false;
    }
  }

  private void deleteRouteQuietly(CamelliaAdminClient adminClient, String slotId) {
    try {
      adminClient.deleteRoute(slotId);
    } catch (RuntimeException e) {
      log.warn(
          "[redis-pinned-driver] route DELETE cleanup failed, route may remain: slotId={}",
          slotId,
          e);
    }
  }

  private void flushQuietly(Jedis jedis, int dbIndex, String verb, String slotId) {
    try {
      jedis.select(dbIndex);
      jedis.flushDB();
    } catch (RuntimeException cleanupEx) {
      log.warn(
          "[redis-pinned-driver] {} self-cleanup flushDB failed, db may keep half-written data:"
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
}
