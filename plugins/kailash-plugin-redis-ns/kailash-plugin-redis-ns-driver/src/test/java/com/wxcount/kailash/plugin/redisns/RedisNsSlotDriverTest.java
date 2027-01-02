/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.redisns.driver.RedisNsPluginProperties;
import com.wxcount.kailash.plugin.redisns.driver.RedisNsSlotDriver;
import com.wxcount.kailash.redis.common.AclRuleComposer;
import com.wxcount.kailash.redis.common.CamelliaAdminBackendException;
import com.wxcount.kailash.redis.common.CamelliaAdminClient;
import com.wxcount.kailash.redis.common.CamelliaInstanceAttributes;
import com.wxcount.kailash.redis.common.KeySnapshot;
import com.wxcount.kailash.redis.common.RedisSnapshotCodec;
import com.wxcount.kailash.redis.common.RoutePut;
import com.wxcount.kailash.redis.common.RouteSummary;
import com.wxcount.kailash.sdk.driver.AcquireResult;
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
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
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
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisNsSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(RedisNsSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String INSTANCE_NAME = "ut-redis-ns";

  private static final String PROXY_ENDPOINT = "redis://ut-proxy:16401";

  private static final String BACKEND_URL = "redis://ut-backend:6379";

  private static final String CAMELLIA_ADMIN_BASE = "http://ut-camellia:8081";

  private static final String UT_ACL_GEN_PASS = "ut-acl-genpass-0123456789abcdef0123456789abcdef";

  private Jedis jedis;
  private Jedis proxyJedis;
  private CamelliaAdminClient adminClient;
  private InstanceCatalog catalog;
  private InstanceHandle instanceHandle;
  private InstanceDescriptor instance;
  private RedisNsSlotDriver driver;
  private InMemorySnapshotStore snapshotStore;

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  @BeforeEach
  void setUp() {
    jedis = mock(Jedis.class);
    when(jedis.aclGenPass()).thenReturn(UT_ACL_GEN_PASS);

    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>(ScanParams.SCAN_POINTER_START, List.of()));

    adminClient = mock(CamelliaAdminClient.class);

    proxyJedis = mock(Jedis.class);
    AtomicReference<String> probeValue = new AtomicReference<>();
    doAnswer(
            inv -> {
              probeValue.set(inv.getArgument(1));
              return "OK";
            })
        .when(jedis)
        .set(anyString(), anyString());
    when(proxyJedis.get(anyString())).thenAnswer(inv -> probeValue.get());

    instanceHandle =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis-ns",
            "8",
            PROXY_ENDPOINT,
            null,
            new SlotCredentials("kailash_ops", "ops-pass", null),
            Map.of(
                CamelliaInstanceAttributes.BACKEND_URL, BACKEND_URL,
                CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL, CAMELLIA_ADMIN_BASE,
                CamelliaInstanceAttributes.CAMELLIA_ADMIN_API_KEY, "ut-admin-key"));
    instance =
        new InstanceDescriptor(
            INSTANCE_NAME, "redis-ns", "8", PROXY_ENDPOINT, null, true, 0L, 1, "LOCAL", null, null);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("redis-ns", INSTANCE_NAME)).thenReturn(instanceHandle);

    snapshotStore = new InMemorySnapshotStore();
    driver =
        new RedisNsSlotDriver(
            catalog,
            snapshotStore,
            new RedisNsPluginProperties(),
            h -> jedis,
            h -> adminClient,
            endpoint -> proxyJedis);
    driverLogger = (Logger) LoggerFactory.getLogger(RedisNsSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    driverLogger.detachAppender(logEvents);
  }

  @Test
  void categoryId_isRedisNs() {
    assertThat(driver.categoryId()).isEqualTo("redis-ns");
  }

  @Test
  void supportedVersions_isRedis8() {
    assertThat(driver.supportedVersions()).containsExactly("8");
  }

  @Test
  void requiresInstances_isTrue() {
    assertThat(driver.requiresInstances()).isTrue();
  }

  @Test
  void requiresAdminCredentials_isTrue() {
    assertThat(driver.requiresAdminCredentials()).isTrue();
  }

  @Test
  void maxCapacity_fromProperties() {
    assertThat(driver.maxCapacity()).isEqualTo(new RedisNsPluginProperties().getMaxCapacity());
    RedisNsPluginProperties tuned = new RedisNsPluginProperties();
    tuned.setMaxCapacity(777);
    RedisNsSlotDriver tunedDriver =
        new RedisNsSlotDriver(
            catalog, snapshotStore, tuned, h -> jedis, h -> adminClient, endpoint -> proxyJedis);
    assertThat(tunedDriver.maxCapacity()).isEqualTo(777);
  }

  @Test
  void slotPrefix_format() {
    assertThat(AclRuleComposer.slotPrefix("s1")).isEqualTo("1|s1|");
    assertThat(RedisNsSlotDriver.aclUserName("s1")).isEqualTo("slot-s1");
  }

  @Test
  void pickResourceSlot_alwaysEmpty() {
    assertThat(driver.pickResourceSlot(List.of())).isEqualTo(OptionalInt.empty());
    assertThat(driver.pickResourceSlot(List.of("0", "1"))).isEqualTo(OptionalInt.empty());
  }

  @Test
  void acquire_fullSequence_writesBackSlotIdAndNullChannelPrefix() {
    Slot slot = newSlot("s-acq-1");

    AcquireResult out = driver.acquire(shell(slot, new RedisNsSlotSpec(null)));

    assertThat(out.credentials()).isNotNull();
    assertThat(out.credentials().username()).isEqualTo("slot-s-acq-1");
    assertThat(out.credentials().password()).isEqualTo(UT_ACL_GEN_PASS);
    assertThat(out.resourceName()).isEqualTo("s-acq-1");
    assertThat(out.connection()).isInstanceOf(RedisNsConnection.class);
    RedisNsConnection connection = (RedisNsConnection) out.connection();
    assertThat(connection.scheme()).isEqualTo("redis");
    assertThat(connection.host()).isEqualTo("ut-proxy");
    assertThat(connection.port()).isEqualTo(16401);

    InOrder order = inOrder(jedis, adminClient, proxyJedis);
    order.verify(jedis).scan(eq(ScanParams.SCAN_POINTER_START), any(ScanParams.class));
    order.verify(jedis).aclGenPass();
    order.verify(jedis).aclSetUser(eq("slot-s-acq-1"), any(String[].class));
    ArgumentCaptor<RoutePut> routeCaptor = ArgumentCaptor.forClass(RoutePut.class);
    order.verify(adminClient).putRoute(eq("s-acq-1"), routeCaptor.capture());
    order.verify(jedis).set(anyString(), anyString());
    order.verify(adminClient).validate(eq("s-acq-1"), anyString(), anyString());
    order.verify(proxyJedis).auth("slot-s-acq-1", UT_ACL_GEN_PASS);
    order.verify(proxyJedis).get(anyString());
    order.verify(jedis).del(anyString());

    RoutePut route = routeCaptor.getValue();
    assertThat(route.backendUrl()).isEqualTo(BACKEND_URL);
    assertThat(route.db()).isZero();
    assertThat(route.slotUser()).isEqualTo("slot-s-acq-1");
    assertThat(route.slotPassword()).isEqualTo(UT_ACL_GEN_PASS);
    assertThat(route.helperUser()).isNull();
    assertThat(route.helperPassword()).isNull();

    ArgumentCaptor<String> setKey = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> setValue = ArgumentCaptor.forClass(String.class);
    verify(jedis).set(setKey.capture(), setValue.capture());
    String physicalProbeKey = setKey.getValue();
    assertThat(physicalProbeKey).startsWith("1|s-acq-1|kailash:probe:");
    verify(adminClient).validate(eq("s-acq-1"), eq(physicalProbeKey), eq(setValue.getValue()));
    verify(proxyJedis).get(physicalProbeKey.substring("1|s-acq-1|".length()));
    verify(jedis).del(physicalProbeKey);
  }

  @Test
  void acquire_setUserRules_completePrefixDomainContract() {
    Slot slot = newSlot("s-acl");

    driver.acquire(shell(slot, new RedisNsSlotSpec(null)));

    ArgumentCaptor<String[]> rulesCaptor = ArgumentCaptor.forClass(String[].class);
    verify(jedis).aclSetUser(eq("slot-s-acl"), rulesCaptor.capture());
    String prefix = "1|s-acl|";
    assertThat(rulesCaptor.getValue())
        .containsExactlyInAnyOrder(

            "on",
            ">" + UT_ACL_GEN_PASS,
            "~" + prefix + "*",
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

            "-select",
            "-flushdb",
            "-randomkey",
            "-pubsub",
            "-info",
            "-script|flush",
            "-script|kill",
            "-script|debug",
            "-function",
            "-fcall",
            "-fcall_ro",

            "&" + prefix + "*");
  }

  @Test
  void acquire_rejectsRequestedCredentials() {
    Slot slot = newSlot("s-reqcred");
    RedisNsSlotSpec spec = new RedisNsSlotSpec(null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requestedCredentials");
    verify(jedis, never()).aclGenPass();
    verify(adminClient, never()).putRoute(anyString(), any());
  }

  @Test
  void acquire_rejectsPrecreateResourceOverride() {
    Slot slot = newSlot("s-precreate");
    RedisNsSlotSpec spec = new RedisNsSlotSpec(null);
    spec.setPrecreateResource(Boolean.TRUE);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource");
    verify(jedis, never()).aclGenPass();
  }

  @Test
  void acquire_slotWithoutInstance_throwsInternalError() {
    ShellRequest orphan =
        new ShellRequest(
            "s-orphan", "s-orphan", null, new ShellSpec(null, null, null, null, null, null), null);

    assertThatThrownBy(() -> driver.acquire(orphan))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
    verify(jedis, never()).aclGenPass();
  }

  @Test
  void acquire_adminClientFactoryFails_failsFastBeforeTouchingBackend() {
    RedisNsSlotDriver broken =
        new RedisNsSlotDriver(
            catalog,
            snapshotStore,
            new RedisNsPluginProperties(),
            h -> jedis,
            h -> {
              throw new IllegalStateException("missing camellia admin keys");
            },
            endpoint -> proxyJedis);

    assertThatThrownBy(() -> broken.acquire(shell(newSlot("s-nofac"), null)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("missing camellia admin keys");

    verify(jedis, never()).scan(anyString(), any(ScanParams.class));
    verify(jedis, never()).aclGenPass();
    verify(jedis, never()).aclSetUser(anyString(), any(String[].class));
  }

  @Test
  void acquire_putRouteFails_deletesUserAndRouteBeforeRethrow() {
    Slot slot = newSlot("s-putfail");
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-putfail -> 502: backend"))
        .when(adminClient)
        .putRoute(eq("s-putfail"), any(RoutePut.class));

    assertThatThrownBy(() -> driver.acquire(shell(slot, new RedisNsSlotSpec(null))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    InOrder order = inOrder(adminClient, jedis);
    order.verify(adminClient).putRoute(eq("s-putfail"), any(RoutePut.class));

    order.verify(adminClient).deleteRoute("s-putfail");
    order.verify(jedis).aclDelUser("slot-s-putfail");
    verify(adminClient, never()).validate(anyString(), anyString(), anyString());
    verify(proxyJedis, never()).auth(anyString(), anyString());
    verify(proxyJedis, never()).get(anyString());
  }

  @Test
  void acquire_validateFails_deletesRouteAndUserAndProbeKey() {
    Slot slot = newSlot("s-valfail");
    doThrow(new CamelliaAdminBackendException("validate -> 502"))
        .when(adminClient)
        .validate(eq("s-valfail"), anyString(), anyString());

    assertThatThrownBy(() -> driver.acquire(shell(slot, new RedisNsSlotSpec(null))))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    InOrder order = inOrder(adminClient, jedis);
    order.verify(adminClient).putRoute(eq("s-valfail"), any(RoutePut.class));
    order.verify(adminClient).validate(eq("s-valfail"), anyString(), anyString());
    order.verify(adminClient).deleteRoute("s-valfail");
    order.verify(jedis).aclDelUser("slot-s-valfail");

    verify(proxyJedis, never()).auth(anyString(), anyString());
    verify(proxyJedis, never()).get(anyString());

    ArgumentCaptor<String> setKey = ArgumentCaptor.forClass(String.class);
    verify(jedis).set(setKey.capture(), anyString());
    verify(jedis).del(setKey.getValue());
  }

  @Test
  void acquire_proxyReadBackMismatch_failsIntoCleanup() {
    Slot slot = newSlot("s-pmismatch");
    when(proxyJedis.get(anyString())).thenReturn("different-value");

    assertThatThrownBy(() -> driver.acquire(shell(slot, new RedisNsSlotSpec(null))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    InOrder order = inOrder(adminClient, jedis, proxyJedis);
    order.verify(adminClient).putRoute(eq("s-pmismatch"), any(RoutePut.class));
    order.verify(adminClient).validate(eq("s-pmismatch"), anyString(), anyString());
    order.verify(proxyJedis).get(anyString());
    order.verify(adminClient).deleteRoute("s-pmismatch");
    order.verify(jedis).aclDelUser("slot-s-pmismatch");

    ArgumentCaptor<String> setKey = ArgumentCaptor.forClass(String.class);
    verify(jedis).set(setKey.capture(), anyString());
    verify(jedis).del(setKey.getValue());
  }

  @Test
  void acquire_failureCleanup_aclSaveAlsoFails_warnsAndRethrowsOriginal() {
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-savefail -> 502: backend"))
        .when(adminClient)
        .putRoute(eq("s-savefail"), any(RoutePut.class));

    when(jedis.aclSave()).thenReturn("OK").thenThrow(new RuntimeException("ACL SAVE refused"));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("s-savefail"), null, persistingHandle())))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class);
  }

  @Test
  void acquire_failureCleanup_routeDeleteAlsoFails_warnsAndRethrowsOriginal() {
    doThrow(new CamelliaAdminBackendException("validate -> 502"))
        .when(adminClient)
        .validate(eq("s-rdfail"), anyString(), anyString());
    doThrow(new CamelliaAdminBackendException("DELETE /admin/routes/s-rdfail -> 503"))
        .when(adminClient)
        .deleteRoute("s-rdfail");

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("s-rdfail"), null)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class);

    verify(adminClient).deleteRoute("s-rdfail");
    verify(jedis).aclDelUser("slot-s-rdfail");
  }

  @Test
  void acquire_probeKeyDelFails_failsIntoCleanup() {
    doThrow(new JedisConnectionException("DEL refused")).when(jedis).del(anyString());

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("s-delfail"), new RedisNsSlotSpec(null))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(JedisConnectionException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    verify(adminClient).putRoute(eq("s-delfail"), any(RoutePut.class));
    verify(adminClient).deleteRoute("s-delfail");
    verify(jedis).aclDelUser("slot-s-delfail");
    verify(jedis).del(anyString());
  }

  @Test
  void acquire_validateFailsAndProbeDelFails_originalFailureKept_delSuppressed() {
    doThrow(new CamelliaAdminBackendException("validate -> 502"))
        .when(adminClient)
        .validate(eq("s-bothfail"), anyString(), anyString());
    doThrow(new JedisConnectionException("DEL refused")).when(jedis).del(anyString());

    assertThatThrownBy(
            () -> driver.acquire(shell(newSlot("s-bothfail"), new RedisNsSlotSpec(null))))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class)
        .satisfies(
            e -> {

              assertThat(e.getCause().getSuppressed())
                  .anySatisfy(
                      suppressed ->
                          assertThat(suppressed).isInstanceOf(JedisConnectionException.class));
            });

    verify(adminClient).deleteRoute("s-bothfail");
    verify(jedis).aclDelUser("slot-s-bothfail");
    verify(jedis).del(anyString());
  }

  @Test
  void acquire_aclPersistDeclared_savesAclAfterSetUser() {
    Slot slot = newSlot("s-persist");

    driver.acquire(shell(slot, null, persistingHandle()));

    verify(jedis, times(1)).aclSave();
    InOrder order = inOrder(jedis);
    order.verify(jedis).aclSetUser(eq("slot-s-persist"), any(String[].class));
    order.verify(jedis).aclSave();
  }

  @Test
  void acquire_aclPersistAbsent_neverSavesAcl() {
    driver.acquire(shell(newSlot("s-nopersist"), null));
    verify(jedis, never()).aclSave();
  }

  @Test
  void acquire_aclPersist_failureCleanup_savesAfterDelUser() {
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-pfail -> 502: backend"))
        .when(adminClient)
        .putRoute(eq("s-pfail"), any(RoutePut.class));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("s-pfail"), null, persistingHandle())))
        .isInstanceOf(InternalErrorException.class);

    verify(jedis).aclDelUser("slot-s-pfail");
    verify(jedis, times(2)).aclSave();
  }

  @Test
  void acquire_aclPersistAbsent_failureCleanup_neverSaves() {
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-npfail -> 502: backend"))
        .when(adminClient)
        .putRoute(eq("s-npfail"), any(RoutePut.class));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot("s-npfail"), null)))
        .isInstanceOf(InternalErrorException.class);

    verify(jedis).aclDelUser("slot-s-npfail");
    verify(jedis, never()).aclSave();
  }

  @Test
  void provision_nullSeed_isNoOp() {
    driver.provision(seedReq(newSlot("s-prov-null")), null);
    verify(jedis, never()).set(any(byte[].class), any(byte[].class));
  }

  @Test
  void provision_emptySeed_isNoOp() {
    driver.provision(seedReq(newSlot("s-prov-empty")), new RedisNsSeedPayload(List.of()));
    verify(jedis, never()).set(any(byte[].class), any(byte[].class));
  }

  @Test
  void provision_nonNsPayload_throws() {
    assertThatThrownBy(
            () -> driver.provision(seedReq(newSlot("s-prov-bad")), mock(SeedPayload.class)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void provision_unreachableProxy_throwsDirectly_adminUntouched() {
    Slot slot = newSlot("s-prov-unreach");
    SeedRequest unreachable =
        new SeedRequest(
            slot.slotId(),
            slot.slotId(),
            slot.credentials(),
            new RedisNsConnection("redis", "127.0.0.1", 1),
            instanceHandle);

    assertThatThrownBy(
            () ->
                driver.provision(
                    unreachable,
                    new RedisNsSeedPayload(
                        List.of(new RedisNsSeedSpec.SeedEntry("k", "v".getBytes(), null)))))
        .isInstanceOf(InternalErrorException.class);

    verify(jedis, never()).set(any(byte[].class), any(byte[].class));
    verify(jedis, never()).select(anyInt());
  }

  @Test
  void deprovision_deleteRouteThenDelUserThenPrefixScanDel() {
    Slot slot = newSlot("s-dep");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("1|s-dep|k1", "1|s-dep|k2")));

    driver.deprovision(shell(slot, null));

    InOrder order = inOrder(adminClient, jedis);
    order.verify(adminClient).deleteRoute("s-dep");
    order.verify(jedis).aclDelUser("slot-s-dep");
    ArgumentCaptor<ScanParams> scanParams = ArgumentCaptor.forClass(ScanParams.class);
    order.verify(jedis).scan(eq(ScanParams.SCAN_POINTER_START), scanParams.capture());
    assertThat(scanParams.getValue().match()).isEqualTo("1|s-dep|*");
    order.verify(jedis).del(new String[] {"1|s-dep|k1", "1|s-dep|k2"});
  }

  @Test
  void deprovision_malformedRegisteredEndpoint_throwsBadRequest() {
    Slot slot = newSlot("s-dep-bad-ep");
    InstanceHandle badScheme =
        new InstanceHandle(
            INSTANCE_NAME, "redis-ns", "8", "ftp://ut-proxy:16401", null, null, null);

    assertThatThrownBy(() -> driver.deprovision(shell(slot, null, badScheme)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid redis-ns instance endpoint")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
    verify(adminClient, never()).deleteRoute(anyString());
  }

  @Test
  void deprovision_aclPersist_savesAfterDelUser() {
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>(ScanParams.SCAN_POINTER_START, List.of()));

    driver.deprovision(shell(newSlot("s-dep-persist"), null, persistingHandle()));

    InOrder order = inOrder(jedis);
    order.verify(jedis).aclDelUser("slot-s-dep-persist");
    order.verify(jedis).aclSave();
    verify(jedis, times(1)).aclSave();
  }

  @Test
  void deprovision_clearsPrefixDomain_deletesInBatchesOf500() {
    Slot slot = newSlot("s-dep-batch");
    List<String> keys = new ArrayList<>();
    for (int i = 0; i < 600; i++) {
      keys.add("1|s-dep-batch|k" + i);
    }
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>(ScanParams.SCAN_POINTER_START, keys));

    driver.deprovision(shell(slot, null));

    ArgumentCaptor<String[]> dels = ArgumentCaptor.forClass(String[].class);
    verify(jedis, times(2)).del(dels.capture());
    assertThat(dels.getAllValues().get(0)).hasSize(500);
    assertThat(dels.getAllValues().get(1)).hasSize(100);
  }

  @Test
  void deprovision_routeDeleteFails_stillCleansBackendThenRethrows() {
    Slot slot = newSlot("s-dep-route");
    doThrow(new CamelliaAdminBackendException("DELETE -> -1: unreachable"))
        .when(adminClient)
        .deleteRoute("s-dep-route");

    assertThatThrownBy(() -> driver.deprovision(shell(slot, null)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);

    verify(jedis).aclDelUser("slot-s-dep-route");
    verify(jedis).scan(anyString(), any(ScanParams.class));
  }

  @Test
  void deprovision_backendScanFails_wrapsForRetry() {
    Slot slot = newSlot("s-dep-scan");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenThrow(new RuntimeException("backend down"));

    assertThatThrownBy(() -> driver.deprovision(shell(slot, null)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(RuntimeException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);
  }

  @Test
  void deprovision_delUserFails_quietWarn_backendCleanupStillCompletes() {
    Slot slot = newSlot("s-dep-deluser");
    doThrow(new CamelliaAdminBackendException("DELETE -> -1: unreachable"))
        .when(adminClient)
        .deleteRoute("s-dep-deluser");
    doThrow(new JedisConnectionException("connection reset"))
        .when(jedis)
        .aclDelUser("slot-s-dep-deluser");

    assertThatThrownBy(() -> driver.deprovision(shell(slot, null)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);

    verify(jedis).scan(anyString(), any(ScanParams.class));
  }

  @Test
  void deprovision_delUserFailsOnly_dataCleanupCompletes_thenThrowsForRetry() {
    Slot slot = newSlot("s-dep-deluser-only");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(
            new ScanResult<>(ScanParams.SCAN_POINTER_START, List.of("1|s-dep-deluser-only|k1")));
    doThrow(new JedisConnectionException("connection reset"))
        .when(jedis)
        .aclDelUser("slot-s-dep-deluser-only");

    Throwable thrown =
        org.assertj.core.api.Assertions.catchThrowable(() -> driver.deprovision(shell(slot, null)));
    assertThat(thrown).isInstanceOf(InternalErrorException.class);
    assertThat(((InternalErrorException) thrown).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);

    assertThat(thrown).hasCauseInstanceOf(IllegalStateException.class);
    assertThat(thrown.getCause())
        .hasMessageContaining("DELUSER")
        .hasMessageContaining("slot-s-dep-deluser-only");

    verify(adminClient).deleteRoute("s-dep-deluser-only");
    verify(jedis).scan(anyString(), any(ScanParams.class));
    verify(jedis).del(new String[] {"1|s-dep-deluser-only|k1"});
  }

  @Test
  void deprovision_adminClientFactoryFails_failsFastRaw() {
    RedisNsSlotDriver broken =
        new RedisNsSlotDriver(
            catalog,
            snapshotStore,
            new RedisNsPluginProperties(),
            h -> jedis,
            h -> {
              throw new IllegalStateException("missing camellia admin keys");
            },
            endpoint -> proxyJedis);

    assertThatThrownBy(() -> broken.deprovision(shell(newSlot("s-dep-nofac"), null)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("missing camellia admin keys");
    verify(adminClient, never()).deleteRoute(anyString());
    verify(jedis, never()).aclDelUser(anyString());
    verify(jedis, never()).scan(anyString(), any(ScanParams.class));
  }

  @Test
  void snapshot_scansPrefixDomain_storesStrippedLogicalKeys() {
    Slot slot = newSlot("s-snap");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("1|s-snap|app:key1", "1|s-snap|app:key2")));
    when(jedis.dump("1|s-snap|app:key1")).thenReturn(new byte[] {1, 2, 3});
    when(jedis.dump("1|s-snap|app:key2")).thenReturn(new byte[] {4, 5});
    when(jedis.pttl("1|s-snap|app:key1")).thenReturn(5000L);
    when(jedis.pttl("1|s-snap|app:key2")).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot, null));

    assertThat(ref).startsWith(RedisNsSlotDriver.SNAPSHOT_REF_PREFIX);
    ArgumentCaptor<ScanParams> scanParams = ArgumentCaptor.forClass(ScanParams.class);
    verify(jedis).scan(eq(ScanParams.SCAN_POINTER_START), scanParams.capture());
    assertThat(scanParams.getValue().match()).isEqualTo("1|s-snap|*");

    Map<String, KeySnapshot> decoded = RedisSnapshotCodec.decode(snapshotStore.load(ref));
    assertThat(decoded).containsOnlyKeys("app:key1", "app:key2");
    assertThat(decoded.get("app:key1").dump()).isEqualTo(new byte[] {1, 2, 3});
    assertThat(decoded.get("app:key1").ttlMillis()).isEqualTo(5000L);
    assertThat(decoded.get("app:key2").ttlMillis()).isEqualTo(-1L);

    verify(jedis, never()).select(anyInt());
  }

  @Test
  void snapshot_multiPageAccumulates() {
    Slot slot = newSlot("s-snap-multi");
    when(jedis.scan(eq("0"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("42", List.of("1|s-snap-multi|a", "1|s-snap-multi|b")));
    when(jedis.scan(eq("42"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("1|s-snap-multi|c")));
    when(jedis.dump(anyString())).thenReturn(new byte[] {1});
    when(jedis.pttl(anyString())).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot, null));

    assertThat(RedisSnapshotCodec.decode(snapshotStore.load(ref))).hasSize(3);
    verify(jedis, times(3)).dump(anyString());
  }

  @Test
  void snapshot_scanReemitsKey_dedupesToSingleEntry() {
    Slot slot = newSlot("s-snap-dedup");
    when(jedis.scan(eq("0"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("7", List.of("1|s-snap-dedup|dup")));
    when(jedis.scan(eq("7"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("1|s-snap-dedup|dup")));
    when(jedis.dump("1|s-snap-dedup|dup")).thenReturn(new byte[] {9});
    when(jedis.pttl("1|s-snap-dedup|dup")).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot, null));

    assertThat(RedisSnapshotCodec.decode(snapshotStore.load(ref))).hasSize(1);
  }

  @Test
  void snapshot_pttlMinusTwo_keySkipped_notResurrected() {
    Slot slot = newSlot("s-snap-gone");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(
            new ScanResult<>("0", List.of("1|s-snap-gone|vanished", "1|s-snap-gone|alive")));
    when(jedis.dump(anyString())).thenReturn(new byte[] {1});
    when(jedis.pttl("1|s-snap-gone|vanished")).thenReturn(-2L);
    when(jedis.pttl("1|s-snap-gone|alive")).thenReturn(-1L);

    String ref = driver.snapshot(shell(slot, null));

    Map<String, KeySnapshot> decoded = RedisSnapshotCodec.decode(snapshotStore.load(ref));
    assertThat(decoded).containsOnlyKeys("alive");
    assertThat(decoded.get("alive").ttlMillis()).isEqualTo(-1L);
  }

  @Test
  void snapshot_overLimit_failsFast() {
    RecordingStore recording = new RecordingStore();
    RedisNsPluginProperties low = new RedisNsPluginProperties();
    low.setSnapshotMaxBytes(16L);
    RedisNsSlotDriver lowDriver =
        new RedisNsSlotDriver(
            catalog, recording, low, h -> jedis, h -> adminClient, endpoint -> proxyJedis);
    Slot slot = newSlot("s-snap-limit");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("1|s-snap-limit|big", "1|s-snap-limit|small")));
    when(jedis.dump("1|s-snap-limit|big")).thenReturn(new byte[100]);

    assertThatThrownBy(() -> lowDriver.snapshot(shell(slot, null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("16")
        .hasMessageContaining("snapshot-max-bytes")
        .hasMessageContaining("not silently truncated")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);

    verify(jedis, times(1)).dump(anyString());
    assertThat(recording.saves).isZero();
  }

  @Test
  void snapshot_nonPrefixedKey_failsFast() {
    Slot slot = newSlot("s-snap-corrupt");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("other-slot|leak")));

    assertThatThrownBy(() -> driver.snapshot(shell(slot, null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("other-slot|leak");
  }

  @Test
  void snapshot_scanFails_wrapsSnapshotFailed() {
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenThrow(new JedisConnectionException("backend gone"));

    assertThatThrownBy(() -> driver.snapshot(shell(newSlot("s-snap-err"), null)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void restore_clearsPrefixDomain_thenRestoresPhysicalKeys() {
    Slot slot = newSlot("s-restore");
    Map<String, byte[]> dumps = new LinkedHashMap<>();
    dumps.put("app:k1", new byte[] {1});
    dumps.put("app:k2", new byte[] {2});
    saveSnapshot("ref-r1", dumps);
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("1|s-restore|stale")));

    driver.restoreSameNamespace(shell(slot, null), "ref-r1");

    InOrder order = inOrder(jedis);

    ArgumentCaptor<ScanParams> scanParams = ArgumentCaptor.forClass(ScanParams.class);
    order.verify(jedis).scan(eq(ScanParams.SCAN_POINTER_START), scanParams.capture());
    assertThat(scanParams.getValue().match()).isEqualTo("1|s-restore|*");
    order.verify(jedis).del(new String[] {"1|s-restore|stale"});
    ArgumentCaptor<RestoreParams> params1 = ArgumentCaptor.forClass(RestoreParams.class);
    ArgumentCaptor<RestoreParams> params2 = ArgumentCaptor.forClass(RestoreParams.class);
    order
        .verify(jedis)
        .restore(eq("1|s-restore|app:k1"), eq(0L), eq(new byte[] {1}), params1.capture());
    order
        .verify(jedis)
        .restore(eq("1|s-restore|app:k2"), eq(0L), eq(new byte[] {2}), params2.capture());

    assertThat(params1.getValue())
        .usingRecursiveComparison()
        .isEqualTo(RestoreParams.restoreParams().replace());
    assertThat(params2.getValue())
        .usingRecursiveComparison()
        .isEqualTo(RestoreParams.restoreParams().replace());
  }

  @Test
  void restore_preservesTtl() {
    Slot slot = newSlot("s-restore-ttl");
    Map<String, KeySnapshot> entries = new LinkedHashMap<>();
    entries.put("ttl:yes", new KeySnapshot(new byte[] {1}, 5000L));
    entries.put("ttl:no", new KeySnapshot(new byte[] {2}, -1L));
    snapshotStore.save("ref-ttl", RedisSnapshotCodec.encode(entries));

    driver.restoreSameNamespace(shell(slot, null), "ref-ttl");

    verify(jedis)
        .restore(
            eq("1|s-restore-ttl|ttl:yes"), eq(5000L), eq(new byte[] {1}), any(RestoreParams.class));
    verify(jedis)
        .restore(
            eq("1|s-restore-ttl|ttl:no"), eq(0L), eq(new byte[] {2}), any(RestoreParams.class));
  }

  @Test
  void restore_zeroTtlEntry_skipped_notResurrectedAsNeverExpiring() {
    Slot slot = newSlot("s-restore-zero");
    Map<String, KeySnapshot> entries = new LinkedHashMap<>();
    entries.put("ttl:zero", new KeySnapshot(new byte[] {1}, 0L));
    entries.put("ttl:positive", new KeySnapshot(new byte[] {2}, 3000L));
    snapshotStore.save("ref-zero", RedisSnapshotCodec.encode(entries));

    driver.restoreSameNamespace(shell(slot, null), "ref-zero");

    verify(jedis, never())
        .restore(
            eq("1|s-restore-zero|ttl:zero"),
            anyLong(),
            any(byte[].class),
            any(RestoreParams.class));
    verify(jedis)
        .restore(
            eq("1|s-restore-zero|ttl:positive"),
            eq(3000L),
            eq(new byte[] {2}),
            any(RestoreParams.class));
  }

  @Test
  void restore_failure_midRestore_cleanupsPrefixDomain() {
    Slot slot = newSlot("s-restore-fail");
    Map<String, byte[]> dumps = new LinkedHashMap<>();
    dumps.put("k1", new byte[] {1});
    saveSnapshot("ref-fail", dumps);
    when(jedis.restore(anyString(), anyLong(), any(byte[].class), any(RestoreParams.class)))
        .thenThrow(new RuntimeException("BUSYKEY"));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot, null), "ref-fail"))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    verify(jedis, times(2)).scan(anyString(), any(ScanParams.class));
  }

  @Test
  void restore_failure_cleanupScanAlsoFails_warnsAndRethrowsOriginal() {
    Slot slot = newSlot("s-restore-cc");
    Map<String, byte[]> dumps = new LinkedHashMap<>();
    dumps.put("k1", new byte[] {1});
    saveSnapshot("ref-cc", dumps);

    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>(ScanParams.SCAN_POINTER_START, List.of()))
        .thenThrow(new JedisConnectionException("backend gone"));
    when(jedis.restore(anyString(), anyLong(), any(byte[].class), any(RestoreParams.class)))
        .thenThrow(new RuntimeException("BUSYKEY"));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot, null), "ref-cc"))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(RuntimeException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
    verify(jedis, times(2)).scan(anyString(), any(ScanParams.class));
  }

  @Test
  void restore_unknownRef_throwsBadRequest() {
    Slot slot = newSlot("s-restore-unknown");

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot, null), "no-such-ref"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist");
  }

  @Test
  void restore_corruptPayload_throwsRestoreFailed() {
    Slot slot = newSlot("s-restore-corrupt");
    snapshotStore.save("ref-corrupt", new byte[] {1, 2, 3});

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot, null), "ref-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void probeHealth_unreachableProxy_returnsDownWithReason() {
    Slot slot = newSlot("s-health-down");
    Slot unreachable =
        new Slot(
            slot.slotId(),
            slot.category(),
            slot.resourceName(),
            new RedisNsConnection("redis", "127.0.0.1", 1),
            null,
            slot.credentials(),
            slot.status(),
            slot.expiresAt(),
            null,
            null,
            null,
            slot.instance());

    ProbeResult.HealthProbe result = driver.probeHealth(unreachable);

    assertThat(result.healthDetail()).contains("proxy probe failed");
    verify(jedis, never()).ping();
  }

  @Test
  void probeHealth_missingCredentials_throwsInternalError() {
    Slot slot = newSlot("s-health-nocred");

    assertThatThrownBy(() -> driver.probeHealth(withCredentials(slot, null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("credentials");
  }

  @Test
  void probeHealth_missingEndpoint_throwsInternalError() {
    Slot slot = newSlot("s-health-noep");

    assertThatThrownBy(() -> driver.probeHealth(withEndpoint(slot, null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no connection (proxy address missing)");
  }

  @Test
  void probeLogs_returnsEmptyPage() {
    ProbeResult.LogsProbe logs = driver.probeLogs(shell(newSlot("s-logs"), null), 2, 50, "kw");

    assertThat(logs.entries()).isEmpty();
    assertThat(logs.total()).isZero();
    assertThat(logs.page()).isEqualTo(2);
    assertThat(logs.size()).isEqualTo(50);
  }

  @Test
  void probeStats_countsPrefixDomainByScan() {
    Slot slot = newSlot("s-stats");
    when(jedis.scan(eq("0"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("7", List.of("1|s-stats|a", "1|s-stats|b")));
    when(jedis.scan(eq("7"), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of("1|s-stats|c")));

    ProbeResult.StatsProbe stats = driver.probeStats(slot);

    assertThat(stats.docCount()).isEqualTo(3L);
    assertThat(stats.extra()).containsEntry("prefix", "1|s-stats|");
  }

  @Test
  void probeStats_failure_returnsSentinel() {
    Slot slot = newSlot("s-stats-err");
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenThrow(new RuntimeException("backend down"));

    ProbeResult.StatsProbe stats = driver.probeStats(slot);

    assertThat(stats.docCount()).isEqualTo(-1L);
    assertThat(stats.sizeBytes()).isEqualTo("unknown");
    assertThat(stats.extra()).isEmpty();
  }

  @Test
  void probeStats_instanceNotRegistered_propagatesIllegalState() {
    when(catalog.require("redis-ns", INSTANCE_NAME))
        .thenThrow(new IllegalStateException("instance not registered"));
    Slot slot = newSlot("s-stats-unreg");

    assertThatThrownBy(() -> driver.probeStats(slot)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void probeStats_slotWithoutBoundInstance_propagatesInternalError() {
    Slot noInstance =
        new Slot(
            "s-noinst",
            "redis-ns",
            "s-noinst",
            new RedisNsConnection("redis", "ut-proxy", 16401),
            null,
            new SlotCredentials("slot-s-noinst", "ut-slot-pass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> driver.probeStats(noInstance))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void probeInstanceHealth_bothLegsUp_returnsUp() throws IOException {
    try (ServerSocket proxyPort = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      when(jedis.ping()).thenReturn("PONG");

      InstanceHealth health =
          driver.probeInstanceHealth(withEndpoint("redis://127.0.0.1:" + proxyPort.getLocalPort()));

      assertThat(health.up()).isTrue();
      assertThat(health.detail()).contains("proxy").contains("PING");
    }
  }

  @Test
  void probeInstanceHealth_backendPingFails_returnsDown() throws IOException {
    try (ServerSocket proxyPort = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      when(jedis.ping()).thenThrow(new RuntimeException("WRONGPASS"));

      InstanceHealth health =
          driver.probeInstanceHealth(withEndpoint("redis://127.0.0.1:" + proxyPort.getLocalPort()));

      assertThat(health.up()).isFalse();
      assertThat(health.detail()).contains("PING failed");

      List<ILoggingEvent> warns =
          logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
      assertThat(warns).hasSize(1);
      assertThat(warns.get(0).getFormattedMessage())
          .contains("instance probe failed")
          .contains(INSTANCE_NAME)
          .contains("WRONGPASS");
      assertThat(warns.get(0).getThrowableProxy()).isNotNull();
    }
  }

  @Test
  void probeInstanceHealth_proxyPortDead_returnsDown() throws IOException {
    int deadPort;
    try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      deadPort = s.getLocalPort();
    }
    when(jedis.ping()).thenReturn("PONG");

    InstanceHealth health =
        driver.probeInstanceHealth(withEndpoint("redis://127.0.0.1:" + deadPort));

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("proxy");

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME)
        .contains("unreachable");
  }

  @Test
  void probeInstanceHealth_badRequestCredentials_propagates() throws IOException {
    RedisNsSlotDriver broken =
        new RedisNsSlotDriver(
            catalog,
            snapshotStore,
            new RedisNsPluginProperties(),
            h -> {
              throw new BadRequestException(
                  KailashErrorCode.INVALID_ARGUMENT,
                  "redis-ns instance adminCredentials must carry username+password (ACL-protected"
                      + " backend): instance "
                      + INSTANCE_NAME);
            },
            h -> adminClient,
            endpoint -> proxyJedis);
    try (ServerSocket proxyPort = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      assertThatThrownBy(
              () ->
                  broken.probeInstanceHealth(
                      withEndpoint("redis://127.0.0.1:" + proxyPort.getLocalPort())))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("must carry username+password");
    }
  }

  @Test
  void probeInstanceHealth_endpointWithoutPort_throwsBadRequest() {
    assertThatThrownBy(() -> driver.probeInstanceHealth(withEndpoint("redis://ut-proxy-no-port")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("no host:port");
  }

  @Test
  void probeInstanceHealth_malformedEndpoint_throwsBadRequest() {
    assertThatThrownBy(() -> driver.probeInstanceHealth(withEndpoint("not a valid uri")))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void reconcile_cleansOrphanRoutesAclUsersAndPrefixData() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(
                new RouteSummary("s-live", 0, true), new RouteSummary("s-ghost-route", 0, true)));
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash_ops", "slot-s-live", "slot-s-ghost-acl"))
        .thenReturn(List.of("default", "kailash_ops", "slot-s-live", "slot-s-ghost-acl"));
    Slot live = newSlot("s-live");

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(live));

    assertThat(result.missingResourceSlotIds()).isEmpty();
    assertThat(result.deletedRouteSlotIds()).containsExactly("s-ghost-route");
    assertThat(result.deletedAclUsernames()).containsExactly("slot-s-ghost-acl");
    assertThat(result.helperUserRestored()).isFalse();

    InOrder order = inOrder(adminClient, jedis);

    order.verify(adminClient).getRoutes();
    order.verify(jedis).aclUsers();
    order.verify(adminClient).getRoutes();
    order.verify(jedis).aclUsers();
    order.verify(jedis).scan(eq(ScanParams.SCAN_POINTER_START), matchOf("1|s-ghost-route|*"));
    order.verify(jedis).scan(eq(ScanParams.SCAN_POINTER_START), matchOf("1|s-ghost-acl|*"));
    order.verify(adminClient).deleteRoute("s-ghost-route");
    order.verify(jedis).aclDelUser("slot-s-ghost-acl");

    verify(jedis, never()).scan(anyString(), matchOf("1|s-live|*"));
  }

  @Test
  void reconcile_slotAppearsMidRound_newSlotUntouched() {
    when(adminClient.getRoutes())
        .thenReturn(List.of(new RouteSummary("s-live", 0, true)))
        .thenReturn(
            List.of(
                new RouteSummary("s-live", 0, true),
                new RouteSummary("s-new", 0, true)));
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash_ops", "slot-s-live", "slot-s-new"))
        .thenReturn(List.of("default", "kailash_ops", "slot-s-live", "slot-s-new"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(newSlot("s-live")));

    verify(adminClient, never()).deleteRoute(anyString());
    verify(jedis, never()).aclDelUser(anyString());

    verify(jedis, never()).scan(anyString(), matchOf("1|s-new|*"));
    assertThat(result.deletedRouteSlotIds()).isEmpty();
    assertThat(result.deletedAclUsernames()).isEmpty();
    assertThat(result.missingResourceSlotIds()).isEmpty();
  }

  @Test
  void reconcile_aclUserAppearsMidRound_newSlotRouteUntouched() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(new RouteSummary("s-live", 0, true), new RouteSummary("s-new", 0, true)))
        .thenReturn(
            List.of(new RouteSummary("s-live", 0, true), new RouteSummary("s-new", 0, true)));
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash_ops", "slot-s-live"))
        .thenReturn(List.of("default", "kailash_ops", "slot-s-live", "slot-s-new"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(newSlot("s-live")));

    verify(adminClient, never()).deleteRoute("s-new");
    verify(jedis, never()).aclDelUser("slot-s-new");
    verify(jedis, never()).scan(anyString(), matchOf("1|s-new|*"));
    assertThat(result.deletedRouteSlotIds()).isEmpty();
    assertThat(result.deletedAclUsernames()).isEmpty();
  }

  @Test
  void reconcile_prefixClearFailsRound1_routeKeptAsAnchor_dataClearedNextRound() {
    StatefulCamelliaAdminFake admin = new StatefulCamelliaAdminFake();
    admin.seed(new RouteSummary("s-live", 0, true));
    admin.seed(new RouteSummary("s-orphan", 0, true));
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash_ops"))
        .thenReturn(List.of("default", "kailash_ops"));
    doThrow(new JedisConnectionException("backend busy"))
        .when(jedis)
        .scan(anyString(), any(ScanParams.class));

    assertThatThrownBy(
            () -> newDriver(admin, jedis).reconcile(instanceHandle, List.of(newSlot("s-live"))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("reconcile cleanup failed midway");
    assertThat(admin.hasRoute("s-orphan")).as("第一轮数据清理失败 → 孤儿路由依据保留（下轮仍可发现）").isTrue();

    Jedis recovered = mock(Jedis.class);
    when(recovered.aclUsers())
        .thenReturn(List.of("default", "kailash_ops"))
        .thenReturn(List.of("default", "kailash_ops"));
    doAnswer(
            inv -> {
              ScanParams params = inv.getArgument(1);
              admin.trace().add("clearPrefix:" + params.match());
              return new ScanResult<>(ScanParams.SCAN_POINTER_START, List.of());
            })
        .when(recovered)
        .scan(anyString(), any(ScanParams.class));
    ReconcileResult second =
        newDriver(admin, recovered).reconcile(instanceHandle, List.of(newSlot("s-live")));

    assertThat(second.deletedRouteSlotIds()).containsExactly("s-orphan");
    assertThat(admin.hasRoute("s-orphan")).isFalse();

    assertThat(admin.trace()).containsExactly("clearPrefix:1|s-orphan|*", "deleteRoute:s-orphan");
  }

  @Test
  void reconcile_aclPersist_savesOnlyWhenOrphanUserDeleted() {
    when(adminClient.getRoutes()).thenReturn(List.of());
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash_ops", "slot-s-ghost"));
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>(ScanParams.SCAN_POINTER_START, List.of()));

    driver.reconcile(persistingHandle(), List.of(newSlot("s-live")));

    verify(jedis).aclDelUser("slot-s-ghost");
    verify(jedis, times(1)).aclSave();

    when(adminClient.getRoutes()).thenReturn(List.of(new RouteSummary("s-live", 0, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash_ops", "slot-s-live"));
    driver.reconcile(persistingHandle(), List.of(newSlot("s-live")));
    verify(jedis, times(1)).aclSave();
  }

  @Test
  void reconcile_activeSlotMissingResource_reportsMissing() {
    when(adminClient.getRoutes()).thenReturn(List.of());
    when(jedis.aclUsers()).thenReturn(List.of("default", "slot-s-half"));

    ReconcileResult result =
        driver.reconcile(instanceHandle, List.of(newSlot("s-half"), newSlot("s-full")));

    assertThat(result.missingResourceSlotIds()).containsExactlyInAnyOrder("s-half", "s-full");
    assertThat(result.deletedRouteSlotIds()).isEmpty();
    assertThat(result.deletedAclUsernames()).isEmpty();
  }

  @Test
  void reconcile_routeSourceFailure_abortsZeroCleanup() {
    when(adminClient.getRoutes()).thenThrow(new CamelliaAdminBackendException("GET -> -1"));
    when(jedis.aclUsers()).thenReturn(List.of("slot-s-x"));

    assertThatThrownBy(() -> driver.reconcile(instanceHandle, List.of()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("reconcile aborted")
        .hasMessageContaining("camellia route list unreadable")
        .hasMessageContaining(INSTANCE_NAME)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class);
    verify(adminClient, never()).deleteRoute(anyString());
    verify(jedis, never()).aclDelUser(anyString());
    verify(jedis, never()).scan(anyString(), any(ScanParams.class));
  }

  @Test
  void reconcile_aclSourceFailure_abortsZeroCleanup() {
    when(adminClient.getRoutes()).thenReturn(List.of());
    when(jedis.aclUsers()).thenThrow(new RuntimeException("backend down"));

    assertThatThrownBy(() -> driver.reconcile(instanceHandle, List.of()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("reconcile cleanup failed midway")
        .hasMessageContaining(INSTANCE_NAME)
        .hasCauseInstanceOf(RuntimeException.class);
    verify(jedis, never()).aclDelUser(anyString());
  }

  @Test
  void reconcile_buildsAdminClientOnce() {
    when(adminClient.getRoutes()).thenReturn(List.of(new RouteSummary("s-ghost-once", 0, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash_ops"));
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenReturn(new ScanResult<>(ScanParams.SCAN_POINTER_START, List.of()));
    CamelliaAdminClient delegate = adminClient;
    int[] builds = {0};
    RedisNsSlotDriver onceDriver =
        new RedisNsSlotDriver(
            catalog,
            snapshotStore,
            new RedisNsPluginProperties(),
            h -> jedis,
            h -> {
              builds[0]++;
              return delegate;
            },
            endpoint -> proxyJedis);

    onceDriver.reconcile(instanceHandle, List.of());

    assertThat(builds[0]).isEqualTo(1);

    verify(delegate, times(2)).getRoutes();
    verify(delegate).deleteRoute("s-ghost-once");
  }

  @Test
  void productionFactories_buildFromAttributes() {
    assertThat(RedisNsSlotDriver.camelliaAdminClient(instanceHandle)).isNotNull();
  }

  @Test
  void productionFactories_missingAttribute_failsFast() {
    InstanceHandle noAttrs =
        new InstanceHandle(INSTANCE_NAME, "redis-ns", "8", PROXY_ENDPOINT, null, null, Map.of());

    assertThatThrownBy(() -> RedisNsSlotDriver.camelliaAdminClient(noAttrs))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL)
        .hasMessageContaining(INSTANCE_NAME);
    assertThatThrownBy(() -> RedisNsSlotDriver.adminJedis(noAttrs))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(CamelliaInstanceAttributes.BACKEND_URL);
  }

  @Test
  void productionAdminJedis_missingAdminCredentials_failsFast() {
    InstanceHandle noCred =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis-ns",
            "8",
            PROXY_ENDPOINT,
            null,
            null,
            Map.of(CamelliaInstanceAttributes.BACKEND_URL, BACKEND_URL));

    assertThatThrownBy(() -> RedisNsSlotDriver.adminJedis(noCred))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("adminCredentials");
  }

  @Test
  void productionAdminJedis_nullAdminPassword_failsFast() {
    InstanceHandle tokenCreds =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis-ns",
            "8",
            PROXY_ENDPOINT,
            null,
            new SlotCredentials(null, null, "ut-token"),
            Map.of(CamelliaInstanceAttributes.BACKEND_URL, BACKEND_URL));

    assertThatThrownBy(() -> RedisNsSlotDriver.adminJedis(tokenCreds))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("adminCredentials");
  }

  @Test
  void productionAdminJedis_refusedBackend_propagatesRawConnectionFailure() {
    Map<String, String> attrs = new LinkedHashMap<>(instanceHandle.attributes());
    attrs.put(CamelliaInstanceAttributes.BACKEND_URL, "redis://127.0.0.1:1");
    InstanceHandle refused =
        new InstanceHandle(
            INSTANCE_NAME,
            "redis-ns",
            "8",
            PROXY_ENDPOINT,
            null,
            new SlotCredentials("kailash_ops", "ops-pass", null),
            attrs);

    assertThatThrownBy(() -> RedisNsSlotDriver.adminJedis(refused))
        .isInstanceOf(JedisConnectionException.class);
  }

  @Test
  void probeHealth_delFailsAfterSuccessfulSet_staysUp() throws Exception {
    try (MiniRespStub stub = MiniRespStub.start("DEL")) {
      Slot probe =
          new Slot(
              "s-del-fail",
              "redis-ns",
              "s-del-fail",
              new RedisNsConnection("redis", "127.0.0.1", stub.port()),
              null,
              new SlotCredentials("slot-s-del-fail", "pw", null),
              SlotStatus.PROVISIONED,
              null,
              null,
              null,
              null,
              instance);
      ProbeResult.HealthProbe result = driver.probeHealth(probe);
      assertThat(result.healthDetail()).isEqualTo("UP");
    }
  }

  private static final class MiniRespStub implements AutoCloseable {

    private final ServerSocket server;
    private final Thread accepter;

    private MiniRespStub(ServerSocket server, Thread accepter) {
      this.server = server;
      this.accepter = accepter;
    }

    static MiniRespStub start(String denyCommand) throws IOException {
      ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
      Thread accepter =
          new Thread(
              () -> {
                try (Socket socket = server.accept()) {
                  serve(socket, denyCommand);
                } catch (IOException ignored) {

                }
              },
              "mini-resp-stub");
      accepter.setDaemon(true);
      accepter.start();
      return new MiniRespStub(server, accepter);
    }

    private static void serve(Socket socket, String denyCommand) throws IOException {
      BufferedReader in =
          new BufferedReader(
              new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
      OutputStream out = socket.getOutputStream();
      while (true) {
        String header = in.readLine();
        if (header == null || header.isEmpty()) {
          return;
        }
        if (!header.startsWith("*")) {
          continue;
        }
        int argCount = Integer.parseInt(header.substring(1));
        String firstArg = null;
        for (int i = 0; i < argCount; i++) {
          String bulkHeader = in.readLine();
          int len = Integer.parseInt(bulkHeader.substring(1));
          char[] buf = new char[len];
          int read = 0;
          while (read < len) {
            int n = in.read(buf, read, len - read);
            if (n < 0) {
              return;
            }
            read += n;
          }
          if (i == 0) {
            firstArg = new String(buf);
          }
          in.readLine();
        }
        if (firstArg != null && firstArg.equalsIgnoreCase(denyCommand)) {
          out.write(
              ("-ERR " + denyCommand + " refused by stub\r\n").getBytes(StandardCharsets.UTF_8));
        } else {
          out.write("+OK\r\n".getBytes(StandardCharsets.UTF_8));
        }
        out.flush();
      }
    }

    int port() {
      return server.getLocalPort();
    }

    @Override
    public void close() throws IOException {
      server.close();
      try {
        accepter.join(2000);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private RedisNsSlotDriver newDriver(CamelliaAdminClient admin, Jedis jedisConn) {
    return new RedisNsSlotDriver(
        catalog,
        snapshotStore,
        new RedisNsPluginProperties(),
        h -> jedisConn,
        h -> admin,
        endpoint -> proxyJedis);
  }

  private static final class StatefulCamelliaAdminFake extends CamelliaAdminClient {

    private final Map<String, RouteSummary> routes = new LinkedHashMap<>();

    private final List<String> opsTrace = new ArrayList<>();

    StatefulCamelliaAdminFake() {
      super("http://stateful-fake.invalid", "fake-api-key");
    }

    void seed(RouteSummary route) {
      routes.put(route.slotId(), route);
    }

    boolean hasRoute(String slotId) {
      return routes.containsKey(slotId);
    }

    List<String> trace() {
      return opsTrace;
    }

    @Override
    public List<RouteSummary> getRoutes() {
      return new ArrayList<>(routes.values());
    }

    @Override
    public void deleteRoute(String slotId) {
      routes.remove(slotId);
      opsTrace.add("deleteRoute:" + slotId);
    }
  }

  private Slot newSlot(String slotId) {
    return new Slot(
        slotId,
        "redis-ns",
        slotId,
        new RedisNsConnection("redis", "ut-proxy", 16401),
        null,
        new SlotCredentials("slot-" + slotId, "ut-slot-pass", null),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        instance);
  }

  private Slot withCredentials(Slot base, SlotCredentials credentials) {
    return new Slot(
        base.slotId(),
        base.category(),
        base.resourceName(),
        base.connection(),
        null,
        credentials,
        base.status(),
        base.expiresAt(),
        null,
        null,
        null,
        base.instance());
  }

  private Slot withEndpoint(Slot base, String endpoint) {
    RedisNsConnection connection;
    if (endpoint == null) {
      connection = null;
    } else {
      java.net.URI uri = java.net.URI.create(endpoint);
      connection = new RedisNsConnection("redis", uri.getHost(), uri.getPort());
    }
    return new Slot(
        base.slotId(),
        base.category(),
        base.resourceName(),
        connection,
        null,
        base.credentials(),
        base.status(),
        base.expiresAt(),
        null,
        null,
        null,
        base.instance());
  }

  private ShellRequest shell(Slot slot, RedisNsSlotSpec spec) {
    return shell(slot, spec, instanceHandle);
  }

  private ShellRequest shell(Slot slot, RedisNsSlotSpec spec, InstanceHandle handle) {
    ShellSpec shellSpec =
        spec == null
            ? new ShellSpec(null, null, null, null, null, null)
            : new RedisNsSpecModule().toShellSpec(spec);
    return new ShellRequest(
        slot.slotId(), slot.slotId(), slot.credentials().username(), shellSpec, handle);
  }

  private InstanceHandle persistingHandle() {
    Map<String, String> attrs = new LinkedHashMap<>(instanceHandle.attributes());
    attrs.put(CamelliaInstanceAttributes.ACL_PERSIST, "true");
    return new InstanceHandle(
        INSTANCE_NAME,
        "redis-ns",
        "8",
        PROXY_ENDPOINT,
        null,
        new SlotCredentials("kailash_ops", "ops-pass", null),
        attrs);
  }

  private SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.slotId(),
        slot.credentials(),
        new RedisNsConnection("redis", "ut-proxy", 16401),
        instanceHandle);
  }

  private void saveSnapshot(String ref, Map<String, byte[]> dumps) {
    Map<String, KeySnapshot> entries = new LinkedHashMap<>();
    dumps.forEach((k, v) -> entries.put(k, new KeySnapshot(v, -1L)));
    snapshotStore.save(ref, RedisSnapshotCodec.encode(entries));
  }

  private InstanceHandle withEndpoint(String endpoint) {
    return new InstanceHandle(
        INSTANCE_NAME,
        "redis-ns",
        "8",
        endpoint,
        null,
        new SlotCredentials("kailash_ops", "ops-pass", null),
        instanceHandle.attributes());
  }

  private static ScanParams matchOf(String expected) {
    return argThat(params -> params != null && expected.equals(params.match()));
  }

  private static final class RecordingStore extends InMemorySnapshotStore {
    int saves;

    @Override
    public void save(String snapshotRef, byte[] payload) {
      saves++;
      super.save(snapshotRef, payload);
    }
  }
}
