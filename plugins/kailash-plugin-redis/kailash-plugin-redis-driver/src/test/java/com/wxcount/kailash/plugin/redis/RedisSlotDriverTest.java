/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.redis.driver.RedisPluginProperties;
import com.wxcount.kailash.plugin.redis.driver.RedisSlotDriver;
import com.wxcount.kailash.redis.common.AclRuleComposer;
import com.wxcount.kailash.redis.common.KeySnapshot;
import com.wxcount.kailash.redis.common.RedisSnapshotCodec;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedConstruction;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.params.RestoreParams;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.resps.ScanResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(RedisSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String INSTANCE_NAME = "ut-redis";

  private static final String INSTANCE_ENDPOINT = "redis://localhost:6379";

  private static final String UT_ACL_GEN_PASS = "ut-acl-genpass-0123456789abcdef0123456789abcdef";

  private Jedis jedis;
  private InstanceCatalog catalog;
  private InstanceHandle instanceHandle;
  private InstanceDescriptor instance;
  private RedisSlotDriver driver;
  private InMemorySnapshotStore snapshotStore;

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  private final Set<String> occupiedResourceNames =
      Collections.newSetFromMap(new ConcurrentHashMap<>());

  private final Object allocationLock = new Object();

  @BeforeEach
  void setUp() {
    jedis = mock(Jedis.class);

    when(jedis.aclGenPass()).thenReturn(UT_ACL_GEN_PASS);

    instanceHandle =
        new InstanceHandle(INSTANCE_NAME, "redis", "8", INSTANCE_ENDPOINT, null, null, null);

    instance =
        new InstanceDescriptor(
            INSTANCE_NAME, "redis", "8", INSTANCE_ENDPOINT, null, true, 0L, 1, null);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("redis", INSTANCE_NAME)).thenReturn(instanceHandle);

    snapshotStore = new InMemorySnapshotStore();
    driver = new RedisSlotDriver(catalog, snapshotStore, new RedisPluginProperties(), h -> jedis);
    driverLogger = (Logger) LoggerFactory.getLogger(RedisSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    driverLogger.detachAppender(logEvents);
  }

  @Test
  void categoryId_isRedis() {
    assertThat(driver.categoryId()).isEqualTo("redis");
  }

  @Test
  void requiresAdminCredentials_isFalse() {
    assertThat(driver.requiresAdminCredentials()).isFalse();
  }

  @Test
  void restoreAndProbeFailureBranchesAreCovered() {
    assertThat(driver.requiresInstances()).isTrue();
    ShellRequest shell = mock(ShellRequest.class);
    when(shell.slotId()).thenReturn("slot-cross");
    when(shell.requestId())
        .thenReturn("req-cross")
        .thenThrow(new IllegalStateException("restore failed"))
        .thenReturn("req-cross");
    assertThatThrownBy(() -> driver.restoreCrossNamespace(shell, "missing"))
        .isInstanceOf(IllegalStateException.class);
    SeedRequest seed = mock(SeedRequest.class);
    when(seed.slotId()).thenReturn("slot-cross-seed");
    when(seed.requestId())
        .thenReturn("req-cross-seed")
        .thenThrow(new IllegalStateException("restore failed"))
        .thenReturn("req-cross-seed");
    assertThatThrownBy(() -> driver.restoreCrossNamespace(seed, "missing"))
        .isInstanceOf(IllegalStateException.class);
    ShellRequest logs = mock(ShellRequest.class);
    when(logs.slotId())
        .thenReturn("slot-logs")
        .thenThrow(new IllegalStateException("logs failed"))
        .thenReturn("slot-logs");
    assertThatThrownBy(() -> driver.probeLogs(logs, 1, 10, ""))
        .isInstanceOf(IllegalStateException.class);
    driver.prepareInstance(instanceHandle);
    Object reason =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            RedisSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(reason).isEqualTo("unsupported_operation");
  }

  @Test
  void acquire_selectsDbAndFlushes_seedNotInAcquire() {
    Slot slot = newSlot("s-acquire-1", "redis");
    RedisSeedSpec seeds =
        new RedisSeedSpec(
            List.of(
                new RedisSeedSpec.SeedEntry("key1", "value1".getBytes(), null),
                new RedisSeedSpec.SeedEntry("key2", "value2".getBytes(), 60L)));
    RedisSlotSpec spec = new RedisSlotSpec(seeds);

    AcquireResult out = driver.acquire(shell(slot, spec));

    verify(jedis).select(Integer.parseInt(slot.resourceName()));
    verify(jedis).flushDB();

    verify(jedis, never()).set( any(byte[].class), any(byte[].class));

    verify(jedis, never()).expire( any(byte[].class), anyLong());

    assertThat(out.credentials()).isNotNull();
    assertThat(out.credentials().username()).isEqualTo("slot-" + slot.slotId());
    assertThat(out.credentials().password()).isEqualTo(UT_ACL_GEN_PASS);
  }

  @Test
  void acquire_withEmptySeeds_onlySelectsAndFlushes() {
    Slot slot = newSlot("s-acquire-empty", "redis");
    RedisSeedSpec emptySeeds = new RedisSeedSpec(List.of());
    RedisSlotSpec spec = new RedisSlotSpec(emptySeeds);

    driver.acquire(shell(slot, spec));

    verify(jedis).select(Integer.parseInt(slot.resourceName()));
    verify(jedis).flushDB();

    verify(jedis, never()).set( any(byte[].class), any(byte[].class));

    verify(jedis, never()).expire( any(byte[].class), anyLong());

  }

  @Test
  void acquire_withNullSeeds_onlySelectsAndFlushes() {
    Slot slot = newSlot("s-acquire-null", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(null);

    driver.acquire(shell(slot, spec));

    verify(jedis).select(Integer.parseInt(slot.resourceName()));
    verify(jedis).flushDB();

    verify(jedis, never()).set( any(byte[].class), any(byte[].class));

  }

  @Test
  void acquire_withPasswordInstance_returnsSlotAclUser_notAdminBackfill() {
    Slot slot = newSlot("s-acquire-cred", "redis");

    InstanceHandle adminHandle =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis",
            "8",
            INSTANCE_ENDPOINT,
            null,
            new SlotCredentials("default", "secret123", null),
            null);
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    AcquireResult out =
        driver.acquire(
            new ShellRequest(
                slot.slotId(),
                slot.resourceName(),
                null,
                RedisSpecTranslator.toShellSpec(spec),
                adminHandle));

    assertThat(out.credentials()).isNotNull();
    assertThat(out.credentials().username()).isEqualTo("slot-" + slot.slotId());
    assertThat(out.credentials().password()).isEqualTo(UT_ACL_GEN_PASS);

    assertThat(out.credentials().password()).isNotEqualTo("secret123");
  }

  @Test
  void acquire_createsSlotAclUser_andReturnsItsCredentials() {
    Slot slot = newSlot("s-acl-core", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.credentials()).isNotNull();
    assertThat(out.credentials().username()).isEqualTo("slot-s-acl-core");
    assertThat(out.credentials().password()).isEqualTo(UT_ACL_GEN_PASS);

    assertThat(out.connection()).isInstanceOf(RedisConnection.class);
    RedisConnection connection = (RedisConnection) out.connection();
    assertThat(connection.host()).isEqualTo("localhost");
    assertThat(connection.port()).isEqualTo(6379);
    assertThat(connection.db()).isEqualTo(Integer.parseInt(slot.resourceName()));
    assertThat(connection.channelPrefix()).isNotBlank();
    assertThat(connection.channelPrefix()).matches("kg_[0-9a-f]{8}");
    assertThat(out.resourceName()).isEqualTo(slot.resourceName());

    ArgumentCaptor<String[]> rulesCaptor = ArgumentCaptor.forClass(String[].class);
    verify(jedis).aclSetUser(eq("slot-s-acl-core"), rulesCaptor.capture());
    String[] rules = rulesCaptor.getValue();
    String prefix = ((RedisConnection) out.connection()).channelPrefix();
    assertThat(rules)
        .containsExactlyInAnyOrder(

            "on",
            ">" + UT_ACL_GEN_PASS,
            "~*",
            "+@all",

            "-swapdb",
            "-move",
            "-migrate",
            "-copy",
            "-monitor",
            "-sync",
            "-psync",
            "-acl",
            "-config",
            "-debug",
            "-module",
            "-shutdown",
            "-slaveof",
            "-replicaof",
            "-function",
            "-flushdb",
            "-flushall",
            "-client|kill",
            "-client|pause",
            "-client|unpause",
            "-client|no-evict",
            "-client|no-touch",

            "&events:" + prefix + ":*",
            "&t:*:events:" + prefix + ":*");
  }

  @Test
  void acquire_aclSetUserFails_deletesUserBeforeRethrow() {
    Slot slot = newSlot("s-acl-setfail", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));
    when(jedis.aclSetUser(anyString(), any(String[].class)))
        .thenThrow(new RuntimeException("setuser rejected"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(RuntimeException.class)
        .cause()
        .hasMessageContaining("setuser rejected");

    verify(jedis).aclDelUser("slot-s-acl-setfail");

    verify(jedis, times(2)).flushDB();
  }

  @Test
  void deprovision_deletesSlotAclUser_afterFlush() {
    Slot slot = acquiredSlot("s-acl-dep");

    driver.deprovision(shell(slot));

    InOrder order = inOrder(jedis);

    order.verify(jedis, times(2)).flushDB();
    order.verify(jedis).aclDelUser("slot-s-acl-dep");
  }

  @Test
  void deprovision_placeholderResourceName_stillDeletesAclUser() {
    Slot corrupted =
        new Slot(
            "s-acl-orphan",
            "redis",
            "redis-db-s-acl-orphan",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);

    assertThatThrownBy(() -> driver.deprovision(shell(corrupted)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("parse failed");

    verify(jedis).aclDelUser("slot-s-acl-orphan");
    verify(jedis, never()).flushDB();
  }

  @Test
  void deprovision_corruptRow_cleanupChannelAlsoFails_preservesCorruptException() {
    Slot corrupted =
        new Slot(
            "s-corrupt-chan",
            "redis",
            "redis-db-s-corrupt-chan",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);
    RedisSlotDriver deadChannel =
        new RedisSlotDriver(
            catalog,
            new InMemorySnapshotStore(),
            new RedisPluginProperties(),
            h -> {
              throw new JedisConnectionException("connection refused");
            });

    assertThatThrownBy(() -> deadChannel.deprovision(shell(corrupted)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("parse failed");
  }

  @Test
  void deprovision_flushFails_stillDeletesAclUserAndRethrows() {
    Slot slot = acquiredSlot("s-acl-flushfail");
    reset(jedis);
    when(jedis.flushDB()).thenThrow(new RuntimeException("redis down"));

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(RuntimeException.class)
        .cause()
        .hasMessageContaining("redis down");

    verify(jedis).aclDelUser("slot-s-acl-flushfail");
  }

  @Test
  void deprovision_aclDelUserFails_warnsAndCompletesWithoutThrowing() {
    Slot slot = acquiredSlot("s-delfail");
    when(jedis.aclDelUser(anyString())).thenThrow(new RuntimeException("deluser rejected"));

    driver.deprovision(shell(slot));

    verify(jedis, times(2)).flushDB();
    verify(jedis).aclDelUser("slot-s-delfail");
  }

  @Test
  void acquire_slotWithoutInstance_throwsInternalError() {
    Slot legacy =
        new Slot(
            "s-legacy",
            "redis",
            null,
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        legacy.slotId(),
                        legacy.resourceName(),
                        null,
                        RedisSpecTranslator.toShellSpec(spec),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(jedis, never()).select(anyInt());

  }

  @Test
  void snapshot_slotWithoutInstance_throwsInternalError() {
    Slot legacy =
        new Slot(
            "s-snap-legacy",
            "redis",
            "7",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(
            () ->
                driver.snapshot(
                    new ShellRequest(
                        legacy.slotId(),
                        legacy.resourceName(),
                        null,
                        new ShellSpec(null, null, null, null, null, null),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(jedis, never()).select(anyInt());

  }

  @Test
  void acquire_instanceNotRegistered_routingMovedToEngine() {
    when(catalog.require("redis", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance redis/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));
    Slot slot = newSlot("s-unregistered", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    driver.acquire(shell(slot, spec));

    verify(catalog, never()).require( anyString(), anyString());

  }

  @Test
  void provision_nonEmptySeed_executesAuthSelectSetExpireAndDebugLog() {
    Slot slot = acquiredSlot("s-prov-ok");
    RedisSeedPayload payload =
        new RedisSeedPayload(
            List.of(
                new RedisSeedSpec.SeedEntry("prov:k1", "prov:v1".getBytes(), null),
                new RedisSeedSpec.SeedEntry("prov:k2", "prov:v2".getBytes(), 60L)));
    try (MockedConstruction<Jedis> mocked = mockConstruction(Jedis.class)) {
      driver.provision(seedReq(slot), payload);
      assertThat(mocked.constructed()).hasSize(1);
      Jedis slotConnection = mocked.constructed().getFirst();
      verify(slotConnection).auth(slot.credentials().username(), slot.credentials().password());
      verify(slotConnection).select(Integer.parseInt(slot.resourceName()));
      verify(slotConnection, times(2)).set(any(byte[].class), any(byte[].class));
      verify(slotConnection).expire(any(byte[].class), eq(60L));
      verify(slotConnection).close();
    }
  }

  @Test
  void provision_failure_throwsDirectly_adminConnectionUntouched() {
    Slot slot = acquiredSlot("s-prov-fail");
    SeedRequest unreachable =
        new SeedRequest(
            slot.slotId(),
            slot.resourceName(),
            slot.credentials(),
            new RedisConnection("redis", "127.0.0.1", 1, null, null),
            instanceHandle);
    RedisSeedPayload payload =
        new RedisSeedPayload(
            List.of(new RedisSeedSpec.SeedEntry("prov:k1", "prov:v1".getBytes(), null)));

    assertThatThrownBy(() -> driver.provision(unreachable, payload))
        .isInstanceOf(InternalErrorException.class);

    verify(jedis, times(1)).flushDB();

    verify(jedis, never()).set( any(byte[].class), any(byte[].class));

  }

  @Test
  void provision_nullSeed_isNoOp() {
    Slot slot = newSlot("s-prov-null", "redis");

    driver.provision(seedReq(slot), null);

    verify(jedis, never()).select(anyInt());

    verify(jedis, never()).set( anyString(), any());

  }

  @Test
  void provision_emptySeed_isNoOp() {
    Slot slot = newSlot("s-prov-empty", "redis");
    RedisSeedSpec emptySeeds = new RedisSeedSpec(List.of());

    driver.provision(seedReq(slot), RedisSpecTranslator.toSeedPayload(emptySeeds));

    verify(jedis, never()).select(anyInt());

    verify(jedis, never()).set( anyString(), any());

  }

  @Test
  void provision_nonRedisPayload_throws() {
    Slot slot = newSlot("s-prov-bad", "redis");
    SeedPayload nonRedisPayload = mock(SeedPayload.class);

    assertThatThrownBy(() -> driver.provision(seedReq(slot), nonRedisPayload))
        .isInstanceOf(InternalErrorException.class);

    verify(jedis, never()).select(anyInt());

  }

  @Test
  void provision_emptyEntriesPayload_isNoOp() {
    Slot slot = acquiredSlot("s-prov-empty-entries");

    driver.provision(seedReq(slot), new RedisSeedPayload(List.of()));
  }

  @Test
  void deprovision_flushesDb() {
    Slot slot = acquiredSlot("s-dep-1");

    driver.deprovision(shell(slot));

    verify(jedis, atLeastOnce()).select(Integer.parseInt(slot.resourceName()));
    verify(jedis, atLeastOnce()).flushDB();
  }

  @Test
  void probeInstanceHealth_factoryThrows_returnsDown() {
    RedisSlotDriver unreachable =
        new RedisSlotDriver(
            catalog,
            new InMemorySnapshotStore(),
            new RedisPluginProperties(),
            h -> {
              throw new JedisConnectionException("connection refused");
            });

    InstanceHealth health = unreachable.probeInstanceHealth(instanceHandle);

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("PING failed").contains("connection refused");
  }

  @Test
  void snapshot_scansKeysAndStoresInMemory() {
    Slot slot = acquiredSlot("s-snap-1");

    ScanResult<String> scanResult = mock(ScanResult.class);
    when(scanResult.getResult()).thenReturn(List.of("snap:key1", "snap:key2"));
    when(scanResult.getCursor()).thenReturn("0");
    when(jedis.scan(eq(ScanParams.SCAN_POINTER_START), any(ScanParams.class)))
        .thenReturn(scanResult);
    when(jedis.dump("snap:key1")).thenReturn(new byte[] {0x01, 0x02, 0x03});
    when(jedis.dump("snap:key2")).thenReturn(new byte[] {0x04, 0x05});

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).isNotBlank();

    verify(jedis, atLeastOnce()).select(Integer.parseInt(slot.resourceName()));
    verify(jedis).scan(eq(ScanParams.SCAN_POINTER_START), any(ScanParams.class));
    verify(jedis).dump("snap:key1");
    verify(jedis).dump("snap:key2");
  }

  @Test
  void snapshot_overLimit_failsFastAndStopsScan() {
    Slot slot = acquiredSlot("s-snap-limit");
    RedisPluginProperties lowLimit = new RedisPluginProperties();
    lowLimit.setSnapshotMaxBytes(16L);
    InMemorySnapshotStore store = new InMemorySnapshotStore();
    RedisSlotDriver lowDriver = new RedisSlotDriver(catalog, store, lowLimit, h -> jedis);

    ScanResult<String> scanResult = mock(ScanResult.class);
    when(scanResult.getResult()).thenReturn(List.of("big:key1", "small:key2"));
    when(scanResult.getCursor()).thenReturn("0");
    when(jedis.scan(eq(ScanParams.SCAN_POINTER_START), any(ScanParams.class)))
        .thenReturn(scanResult);
    when(jedis.dump("big:key1")).thenReturn(new byte[100]);
    when(jedis.dump("small:key2")).thenReturn(new byte[4]);

    assertThatThrownBy(() -> lowDriver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("16")
        .hasMessageContaining("snapshot-max-bytes")
        .hasMessageContaining("not silently truncated")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);

    verify(jedis, times(1)).dump("big:key1");
    verify(jedis, never()).dump("small:key2");
  }

  @Test
  void snapshot_factoryFailure_wrapsSnapshotFailed() {
    RedisSlotDriver unreachable =
        new RedisSlotDriver(
            catalog,
            new InMemorySnapshotStore(),
            new RedisPluginProperties(),
            h -> {
              throw new JedisConnectionException("connection refused");
            });
    Slot slot = newSlot("s-snap-unreachable", "redis");

    assertThatThrownBy(() -> unreachable.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  @DisplayName(
      "P-25: SCAN re-emitting same key dedupes to a single entry (content-equal String keys)")
  void snapshot_scanReemitsKey_dedupesToSingleEntry() {
    Slot slot = acquiredSlot("s-snap-dedup");

    when(jedis.scan(eq("0"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("7", List.of("dup:key")));
    when(jedis.scan(eq("7"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("dup:key")));
    when(jedis.dump("dup:key")).thenReturn(new byte[] {1, 2});
    when(jedis.pttl("dup:key")).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot));

    Map<String, KeySnapshot> decoded = RedisSnapshotCodec.decode(snapshotStore.load(ref));
    assertThat(decoded).hasSize(1);
    assertThat(decoded.get("dup:key").dump()).isEqualTo(new byte[] {1, 2});

    driver.restoreSameNamespace(shell(slot), ref);
    ArgumentCaptor<RestoreParams> paramsCaptor = ArgumentCaptor.forClass(RestoreParams.class);
    verify(jedis, times(1))
        .restore(eq("dup:key"), eq(0L), any(byte[].class), paramsCaptor.capture());

    assertThat(paramsCaptor.getValue())
        .usingRecursiveComparison()
        .isEqualTo(RestoreParams.restoreParams().replace());
  }

  @Test
  @DisplayName("restore failure mid-RESTORE → cleanup FLUSHDB back to empty shell")
  void restore_failure_midRestore_cleanupsToEmptyShell() {
    Slot slot = acquiredSlot("s-restore-failclean");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("rk:1")));
    when(jedis.dump("rk:1")).thenReturn(new byte[] {9});
    when(jedis.pttl("rk:1")).thenReturn(-1L);
    String ref = driver.snapshot(shell(slot));

    when(jedis.restore(anyString(), anyLong(), any(byte[].class), any(RestoreParams.class)))
        .thenThrow(new RuntimeException("BUSYKEY"));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    verify(jedis, times(3)).flushDB();
  }

  @Test
  void restore_restoreAndSelfCleanupFlushBothFail_rethrowsRestoreFailedWithOriginalCause() {
    Slot slot = acquiredSlot("s-restore-flushfail");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("rk:1")));
    when(jedis.dump("rk:1")).thenReturn(new byte[] {9});
    when(jedis.pttl("rk:1")).thenReturn(-1L);
    String ref = driver.snapshot(shell(slot));

    when(jedis.restore(anyString(), anyLong(), any(byte[].class), any(RestoreParams.class)))
        .thenThrow(new RuntimeException("BUSYKEY"));

    when(jedis.flushDB()).thenReturn("OK").thenThrow(new RuntimeException("redis gone"));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(RuntimeException.class)
        .cause()
        .hasMessageContaining("BUSYKEY");

    verify(jedis, times(3)).flushDB();
  }

  @Test
  void restore_fromSnapshot_writesAllKeys() {
    Slot slot = acquiredSlot("s-restore-1");

    ScanResult<String> scanResult = mock(ScanResult.class);
    when(scanResult.getResult()).thenReturn(List.of("rest:key1"));
    when(scanResult.getCursor()).thenReturn("0");
    when(jedis.scan(eq(ScanParams.SCAN_POINTER_START), any(ScanParams.class)))
        .thenReturn(scanResult);
    byte[] dumped = new byte[] {0x06, 0x07, 0x08};
    when(jedis.dump("rest:key1")).thenReturn(dumped);
    when(jedis.pttl("rest:key1")).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot));

    when(jedis.select(anyInt())).thenAnswer(invocation -> null);
    when(jedis.flushDB()).thenAnswer(invocation -> null);
    when(jedis.restore(eq("rest:key1"), eq(0L), eq(dumped), any(RestoreParams.class)))
        .thenAnswer(invocation -> null);

    driver.restoreSameNamespace(shell(slot), ref);

    verify(jedis, atLeastOnce()).select(Integer.parseInt(slot.resourceName()));
    verify(jedis, atLeastOnce()).flushDB();
    ArgumentCaptor<RestoreParams> paramsCaptor = ArgumentCaptor.forClass(RestoreParams.class);
    verify(jedis).restore(eq("rest:key1"), eq(0L), eq(dumped), paramsCaptor.capture());

    assertThat(paramsCaptor.getValue())
        .usingRecursiveComparison()
        .isEqualTo(RestoreParams.restoreParams().replace());
  }

  @Test
  void restore_unknownRef_throwsBadRequestException() {
    Slot slot = acquiredSlot("s-restore-unknown");

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "nonexistent-ref"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist");
  }

  @Test
  void restore_corruptPayload_throwsRestoreFailed() {
    InMemorySnapshotStore corruptStore = new InMemorySnapshotStore();
    corruptStore.save("redis-snap-corrupt", new byte[] {1, 2, 3});
    RedisSlotDriver corruptDriver =
        new RedisSlotDriver(catalog, corruptStore, new RedisPluginProperties(), h -> jedis);
    Slot slot = newSlot("s-restore-corrupt", "redis");

    assertThatThrownBy(() -> corruptDriver.restoreSameNamespace(shell(slot), "redis-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void probeHealth_pingSuccess_returnsUp() {
    when(jedis.ping()).thenReturn("PONG");

    ProbeResult.HealthProbe result = driver.probeHealth(newSlot("s-health-1", "redis"));

    assertThat(result.healthDetail()).isEqualTo("UP");
  }

  @Test
  void probeHealth_pingFailure_returnsDownWithReason() {
    when(jedis.ping()).thenThrow(new RuntimeException("Connection refused"));

    ProbeResult.HealthProbe result = driver.probeHealth(newSlot("s-health-down", "redis"));

    assertThat(result.healthDetail()).contains("PING failed", "Connection refused");
  }

  @Test
  void probeHealth_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("redis", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance redis/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeHealth(newSlot("s-health-unregistered", "redis")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
    verify(jedis, never()).ping();
  }

  @Test
  void probeStats_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("redis", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance redis/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeStats(newSlot("s-stats-unregistered", "redis")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
    verify(jedis, never()).dbSize();
  }

  @Test
  void probeInstanceHealth_pingOk_returnsUp() {
    when(jedis.ping()).thenReturn("PONG");

    InstanceHealth health = driver.probeInstanceHealth(instanceHandle);

    assertThat(health.up()).isTrue();
    assertThat(health.detail()).isEqualTo("PING ok");
  }

  @Test
  void probeInstanceHealth_passesRegisteredCredentialsToFactory() {
    InstanceHandle opsHandle =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis",
            "8",
            INSTANCE_ENDPOINT,
            null,
            new SlotCredentials("kailash_ops", "ops-pass", null),
            null);
    AtomicReference<InstanceHandle> seen = new AtomicReference<>();
    RedisSlotDriver probing =
        new RedisSlotDriver(
            catalog,
            new InMemorySnapshotStore(),
            new RedisPluginProperties(),
            h -> {
              seen.set(h);
              return jedis;
            });
    when(jedis.ping()).thenReturn("PONG");

    assertThat(probing.probeInstanceHealth(opsHandle).up()).isTrue();
    assertThat(seen.get().adminCredentials())
        .isEqualTo(new SlotCredentials("kailash_ops", "ops-pass", null));
  }

  @Test
  void probeInstanceHealth_pingFailure_returnsDown() {
    when(jedis.ping()).thenThrow(new RuntimeException("Connection refused"));

    InstanceHealth health = driver.probeInstanceHealth(instanceHandle);

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("PING failed", "Connection refused");

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME)
        .contains("Connection refused");
    assertThat(warns.get(0).getThrowableProxy()).isNotNull();
  }

  @Test
  void probeInstanceHealth_badRequestCredentials_propagates() {
    RedisSlotDriver broken =
        new RedisSlotDriver(
            catalog,
            snapshotStore,
            new RedisPluginProperties(),
            h -> {
              throw new BadRequestException(
                  KailashErrorCode.INVALID_ARGUMENT,
                  "redis instance adminCredentials must carry password: instance " + INSTANCE_NAME);
            });

    assertThatThrownBy(() -> broken.probeInstanceHealth(instanceHandle))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("must carry password");
  }

  @Test
  void probeStats_returnsDbSize() {
    when(jedis.dbSize()).thenReturn(42L);
    Slot slot = acquiredSlot("s-stats-1");

    ProbeResult.StatsProbe result = driver.probeStats(slot);

    assertThat(result.docCount()).isEqualTo(42L);

    assertThat(result.extra()).containsEntry("dbIndex", parseDatabase(slot));
  }

  @Test
  void probeLogs_returnsEmptyPage() {
    Slot slot = newSlot("s-logs-1", "redis");
    ProbeResult.LogsProbe result = driver.probeLogs(shell(slot), 0, 10, null);

    assertThat(result.entries()).isEmpty();
    assertThat(result.total()).isEqualTo(0L);
  }

  @Test
  void pickResourceSlot_emptyCollection_returnsDb0() {
    OptionalInt pos = driver.pickResourceSlot(List.of());

    assertThat(pos).isPresent();
    assertThat(pos.getAsInt()).isZero();
  }

  @Test
  void pickResourceSlot_partiallyOccupied_returnsSmallestFree() {
    assertThat(driver.pickResourceSlot(List.of("0")).getAsInt()).isEqualTo(1);
    assertThat(driver.pickResourceSlot(List.of("0", "1")).getAsInt()).isEqualTo(2);

    assertThat(driver.pickResourceSlot(List.of("3", "15", "7")).getAsInt()).isZero();

    assertThat(driver.pickResourceSlot(List.of("0", "1", "3")).getAsInt()).isEqualTo(2);
  }

  @Test
  void pickResourceSlot_all16Occupied_returnsEmpty() {
    List<String> all = new ArrayList<>();
    for (int i = 0; i < RedisSlotDriver.DB_COUNT; i++) {
      all.add(String.valueOf(i));
    }

    assertThat(driver.pickResourceSlot(all)).isEmpty();
  }

  @Test
  void pickResourceSlot_nonNumericResourceName_throwsNumberFormat() {
    assertThatThrownBy(() -> driver.pickResourceSlot(List.of("0", "redis-db-slot-x")))
        .isInstanceOf(NumberFormatException.class);
  }

  @Test
  void acquire_dbIndexReadFromResourceName_passesItThrough() {
    Slot slot = newSlot("s-alloc-1", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).isEqualTo(slot.resourceName());
    assertThat(out.resourceName()).matches("\\d+");
    verify(jedis).select(Integer.parseInt(slot.resourceName()));
  }

  @Test
  void acquire_nonNumericResourceName_failsFastWithoutTouchingRedis() {
    Slot corrupted =
        new Slot(
            "s-corrupt",
            "redis",
            "redis-db-s-corrupt",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);

    assertThatThrownBy(
            () -> driver.acquire(shell(corrupted, new RedisSlotSpec(new RedisSeedSpec(List.of())))))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("parse failed");

    verify(jedis, never()).select(anyInt());

  }

  @Test
  void acquire_resourceNameOutOfRange_failsFastWithoutTouchingRedis() {
    Slot corrupted =
        new Slot(
            "s-oob",
            "redis",
            "16",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);

    assertThatThrownBy(
            () -> driver.acquire(shell(corrupted, new RedisSlotSpec(new RedisSeedSpec(List.of())))))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("out of range");
    verify(jedis, never()).select(anyInt());
  }

  @Test
  @DisplayName(
      "acquire: a single method call invokes select/flushDB exactly once each (connection lifecycle correct)")
  void acquire_singleMethod_invokesSelectAndFlushDbExactlyOnce() {
    Slot slot = newSlot("s-life-1", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    driver.acquire(shell(slot, spec));

    verify(jedis, times(1)).select(Integer.parseInt(slot.resourceName()));
    verify(jedis, times(1)).flushDB();
  }

  @Test
  void acquire_closesConnectionAfterVerb() {
    Slot slot = newSlot("s-close-1", "redis");

    driver.acquire(shell(slot, new RedisSlotSpec(new RedisSeedSpec(List.of()))));

    verify(jedis).close();
  }

  @Test
  void acquire_tokenOnlyAdminCredentials_failsFastBeforeConnecting() {
    RedisSlotDriver productionFactory =
        new RedisSlotDriver(catalog, new InMemorySnapshotStore(), new RedisPluginProperties());
    InstanceHandle tokenOnly =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis",
            "8",
            INSTANCE_ENDPOINT,
            null,
            new SlotCredentials(null, null, "jwt-token"),
            null);
    Slot slot = newSlot("s-token-only", "redis");

    assertThatThrownBy(
            () ->
                productionFactory.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        RedisSpecTranslator.toShellSpec(
                            new RedisSlotSpec(new RedisSeedSpec(List.of()))),
                        tokenOnly)))

        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("token-only");
  }

  @Test
  void acquire_adminAuthRejected_closesNewConnectionAndPropagates() {
    RedisSlotDriver productionFactory =
        new RedisSlotDriver(catalog, new InMemorySnapshotStore(), new RedisPluginProperties());
    InstanceHandle wrongPassword =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis",
            "8",
            INSTANCE_ENDPOINT,
            null,
            new SlotCredentials("kailash_ops", "wrong-pass", null),
            null);
    Slot slot = newSlot("s-auth-fail", "redis");

    try (MockedConstruction<Jedis> mocked =
        mockConstruction(
            Jedis.class,
            (j, ctx) ->
                when(j.auth(anyString(), anyString()))
                    .thenThrow(new JedisConnectionException("WRONGPASS denied")))) {
      assertThatThrownBy(
              () ->
                  productionFactory.acquire(
                      new ShellRequest(
                          slot.slotId(),
                          slot.resourceName(),
                          null,
                          RedisSpecTranslator.toShellSpec(
                              new RedisSlotSpec(new RedisSeedSpec(List.of()))),
                          wrongPassword)))
          .isInstanceOf(JedisConnectionException.class)
          .hasMessageContaining("WRONGPASS denied");

      Jedis constructed = mocked.constructed().get(0);
      verify(constructed).auth("kailash_ops", "wrong-pass");
      verify(constructed).close();
    }
  }

  @Test
  @DisplayName("snapshot: multi-page SCAN accumulates all pages, no key missed")
  void snapshot_iteratesAllScanPagesUntilCursorZero() {
    Slot slot = acquiredSlot("s-snap-multi");
    byte[] dumped1 = new byte[] {1, 2, 3};
    byte[] dumped2 = new byte[] {4, 5};
    byte[] dumped3 = new byte[] {6, 7, 8, 9};

    when(jedis.scan(eq("0"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("42", List.of("k1", "k2")));
    when(jedis.scan(eq("42"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("k3")));
    when(jedis.dump(anyString())).thenReturn(dumped1, dumped2, dumped3);

    String ref = driver.snapshot(shell(slot));

    ArgumentCaptor<String> cursors = ArgumentCaptor.forClass(String.class);
    verify(jedis, times(2)).scan(cursors.capture(), any(ScanParams.class));
    assertThat(cursors.getAllValues()).containsExactly("0", "42");

    ArgumentCaptor<String> dumpedKeys = ArgumentCaptor.forClass(String.class);
    verify(jedis, times(3)).dump(dumpedKeys.capture());
    assertThat(dumpedKeys.getAllValues()).containsExactly("k1", "k2", "k3");
    assertThat(ref).startsWith("redis-snap-");
  }

  @Test
  @DisplayName("snapshot→restore: DUMP/RESTORE bytes are symmetric (not GET raw value)")
  void snapshotRestore_dumpRestoreSymmetrically() {
    Slot slot = acquiredSlot("s-snap-dump");
    byte[] dumped = new byte[] {1, 2, 3, 0, 0, 0, 0, (byte) 0xFA, (byte) 0xCE};

    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("k1")));
    when(jedis.dump("k1")).thenReturn(dumped);
    when(jedis.pttl("k1")).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot));
    driver.restoreSameNamespace(shell(slot), ref);

    verify(jedis).dump("k1");

    verify(jedis, never()).get(any(byte[].class));

    ArgumentCaptor<RestoreParams> paramsCaptor = ArgumentCaptor.forClass(RestoreParams.class);
    verify(jedis).restore(eq("k1"), eq(0L), eq(dumped), paramsCaptor.capture());

    assertThat(paramsCaptor.getValue())
        .usingRecursiveComparison()
        .isEqualTo(RestoreParams.restoreParams().replace());
  }

  @Test
  @DisplayName(
      "TTL preserved: snapshot captures PTTL, restore passes TTL through (with TTL→ttl>0; no TTL→0)")
  void snapshotRestore_preservesTtl() {
    Slot slot = acquiredSlot("s-snap-ttl");
    byte[] dumpedWithTtl = new byte[] {1, 2, 3};
    byte[] dumpedNoTtl = new byte[] {4, 5};

    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("ttl:yes", "ttl:no")));
    when(jedis.dump("ttl:yes")).thenReturn(dumpedWithTtl);
    when(jedis.dump("ttl:no")).thenReturn(dumpedNoTtl);

    when(jedis.pttl("ttl:yes")).thenReturn(5000L);
    when(jedis.pttl("ttl:no")).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot));
    driver.restoreSameNamespace(shell(slot), ref);

    verify(jedis).pttl("ttl:yes");
    verify(jedis).pttl("ttl:no");

    ArgumentCaptor<RestoreParams> paramsCaptor = ArgumentCaptor.forClass(RestoreParams.class);
    verify(jedis).restore(eq("ttl:yes"), eq(5000L), eq(dumpedWithTtl), paramsCaptor.capture());
    verify(jedis).restore(eq("ttl:no"), eq(0L), eq(dumpedNoTtl), paramsCaptor.capture());

    assertThat(paramsCaptor.getAllValues())
        .allSatisfy(
            params ->
                assertThat(params)
                    .usingRecursiveComparison()
                    .isEqualTo(RestoreParams.restoreParams().replace()));
  }

  @Test
  void acquire_rejectsRequestedCredentials() {
    Slot slot = newSlot("s-reqcred", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requestedCredentials");

    verify(jedis, never()).select(anyInt());

  }

  @Test
  void acquire_rejectsPrecreateResourceOverride() {
    Slot slot = newSlot("s-precreate", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(null);
    spec.setPrecreateResource(Boolean.TRUE);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource");

    verify(jedis, never()).select(anyInt());

  }

  @Test
  void acquire_malformedRegisteredEndpoint_throwsBadRequest() {
    Slot slot = newSlot("s-bad-ep", "redis");
    InstanceHandle badScheme =
        new InstanceHandle(INSTANCE_NAME, "redis", "8", "ftp://ut:6379", null, null, null);
    InstanceHandle missingPort =
        new InstanceHandle(INSTANCE_NAME, "redis", "8", "redis://ut", null, null, null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        new ShellSpec(null, null, null, null, null, null),
                        badScheme)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid redis instance endpoint")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        new ShellSpec(null, null, null, null, null, null),
                        missingPort)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registered form is redis://<host>:<port>");

    verify(jedis, never()).select(anyInt());

  }

  @Test
  @DisplayName("per-verb connection: concurrent verbs each open their own connection, closed once")
  void perVerbConnection_concurrentVerbs_eachOpensOwnConnection() throws Exception {
    AtomicInteger built = new AtomicInteger();
    List<Jedis> opened = Collections.synchronizedList(new ArrayList<>());
    RedisSlotDriver perVerb =
        new RedisSlotDriver(
            catalog,
            new InMemorySnapshotStore(),
            new RedisPluginProperties(),
            h -> {
              Jedis j = mock(Jedis.class);
              when(j.aclGenPass()).thenReturn("conc-pass");
              when(j.scan(anyString(), any(ScanParams.class)))
                  .thenReturn(new ScanResult<>("0", List.of()));
              when(j.select(anyInt())).thenReturn("OK");
              when(j.flushDB()).thenReturn("OK");
              opened.add(j);
              built.incrementAndGet();
              return j;
            });

    int threads = 8;
    CyclicBarrier start = new CyclicBarrier(threads);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<?>> futures = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        futures.add(
            pool.submit(
                () -> {
                  start.await(30, TimeUnit.SECONDS);
                  Slot slot = newSlot("s-perverb-" + Thread.currentThread().getId(), "redis");
                  AcquireResult out =
                      perVerb.acquire(shell(slot, new RedisSlotSpec(new RedisSeedSpec(List.of()))));
                  Slot acquired = withAcquire(slot, out);
                  perVerb.probeHealth(acquired);
                  perVerb.probeInstanceHealth(instanceHandle);
                  perVerb.probeStats(acquired);
                  String ref = perVerb.snapshot(shell(acquired));
                  perVerb.restoreSameNamespace(shell(acquired), ref);
                  perVerb.deprovision(shell(acquired));
                  return null;
                }));
      }
      for (Future<?> f : futures) {
        f.get(60, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }

    assertThat(built.get()).isEqualTo(threads * 7);
    assertThat(opened).hasSize(threads * 7);
    for (Jedis j : opened) {
      verify(j, times(1)).close();
    }
  }

  private Slot newSlot(String id, String category) {
    String resourceName;
    synchronized (allocationLock) {
      OptionalInt pos = driver.pickResourceSlot(occupiedResourceNames);
      if (pos.isEmpty()) {
        throw new IllegalStateException("test fixture exhausted 16 dbs: " + id);
      }
      resourceName = String.valueOf(pos.getAsInt());
      occupiedResourceNames.add(resourceName);
    }
    return new Slot(
        id,
        category,
        resourceName,
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        instance);
  }

  private Slot withAcquire(Slot base, AcquireResult out) {
    return new Slot(
        base.slotId(),
        base.category(),
        out.resourceName(),
        out.connection(),
        null,
        out.credentials(),
        base.status(),
        null,
        null,
        null,
        null,
        base.instance());
  }

  @Test
  @DisplayName("deprovision flushDB throws → InternalErrorException (retry via engine)")
  void deprovision_flushThrows_propagatesForRetry() {
    Slot input = newSlot("s-flush-dirty", "redis");
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));
    Slot acquired = withAcquire(input, driver.acquire(shell(input, spec)));

    reset(jedis);
    when(jedis.flushDB()).thenThrow(new RuntimeException("Redis connection lost"));

    assertThatThrownBy(() -> driver.deprovision(shell(acquired)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(RuntimeException.class)
        .cause()
        .hasMessageContaining("Redis connection lost");
  }

  private int parseDatabase(Slot slot) {
    String name = slot.resourceName();
    if (name == null) {
      throw new IllegalStateException("slot has no resourceName");
    }
    return Integer.parseInt(name);
  }

  private Slot acquiredSlot(String slotId) {
    Slot slot = newSlot(slotId, "redis");
    AcquireResult out =
        driver.acquire(shell(slot, new RedisSlotSpec(new RedisSeedSpec(List.of()))));
    return withAcquire(slot, out);
  }

  @Test
  @DisplayName(
      "I6: fresh driver instance resolves dbIndex straight from resourceName (no in-memory rebuild)")
  void lookupDbIndex_freshDriverInstance_readsFromResourceName() {
    Slot slot = acquiredSlot("s-i6-restart");
    int dbBefore = parseDatabase(slot);

    RedisSlotDriver restarted =
        new RedisSlotDriver(
            catalog, new InMemorySnapshotStore(), new RedisPluginProperties(), h -> jedis);

    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of()));

    restarted.snapshot(shell(slot));

    verify(jedis, times(2)).select(dbBefore);
  }

  @Test
  @DisplayName("I6: lookupDbIndex fail-fast when resourceName is null")
  void lookupDbIndex_throwsWhenResourceNameNull() {
    Slot orphan =
        new Slot(
            "s-i6-orphan",
            "redis",
            null,
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);

    assertThatThrownBy(() -> driver.snapshot(shell(orphan)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("resourceName null");
  }

  private ShellRequest shell(Slot slot, RedisSlotSpec spec) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        RedisSpecTranslator.toShellSpec(spec),
        instanceHandle);
  }

  private ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        instanceHandle);
  }

  private SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new RedisConnection("redis", "ut", 6379, Integer.parseInt(slot.resourceName()), null),
        instanceHandle);
  }

  @Test
  void probeStats_validDbIndex_returnsDbSize() {
    Slot slot = newSlot("s-stats", "redis");
    when(jedis.dbSize()).thenReturn(42L);

    ProbeResult.StatsProbe stats = driver.probeStats(slot);

    assertThat(stats.docCount()).isEqualTo(42L);
    assertThat(stats.extra()).containsEntry("dbIndex", Integer.parseInt(slot.resourceName()));
  }

  @Test
  void probeStats_adminThrows_returnsSentinel() {
    Slot slot = newSlot("s-stats-err", "redis");
    when(jedis.dbSize()).thenThrow(new RuntimeException("redis down"));

    ProbeResult.StatsProbe stats = driver.probeStats(slot);

    assertThat(stats.docCount()).isEqualTo(-1L);
    assertThat(stats.sizeBytes()).isEqualTo("unknown");
  }

  @Test
  void probeHealth_nullInstance_throwsIllegalState() {
    Slot legacy =
        new Slot(
            "s-legacy",
            "redis",
            "kg_x",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> driver.probeHealth(legacy))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }
}
