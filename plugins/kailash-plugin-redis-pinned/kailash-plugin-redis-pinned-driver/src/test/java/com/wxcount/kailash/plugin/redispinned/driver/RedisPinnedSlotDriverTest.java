/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned.driver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.redispinned.RedisPinnedConnection;
import com.wxcount.kailash.plugin.redispinned.RedisPinnedSeedPayload;
import com.wxcount.kailash.plugin.redispinned.RedisPinnedSeedSpec;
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
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("PMD.CouplingBetweenObjects")
class RedisPinnedSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(RedisPinnedSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String INSTANCE_NAME = "ut-redis-b";
  private static final String PROXY_ENDPOINT = "redis://127.0.0.1:1";
  private static final String BACKEND_URL = "redis://backend:6379";
  private static final String ADMIN_URL = "http://proxy-a:8081";
  private static final String ADMIN_API_KEY = "ut-api-key";
  private static final String HELPER_PASSWORD = "ut-helper-pass";
  private static final String UT_ACL_GEN_PASS = "ut-acl-genpass-0123456789abcdef0123456789abcdef";

  private Jedis jedis;
  private CamelliaAdminClient adminClient;
  private InstanceCatalog catalog;
  private InstanceHandle instanceHandle;
  private InstanceDescriptor instance;
  private RedisPinnedSlotDriver driver;
  private InMemorySnapshotStore snapshotStore;

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  private static Map<String, String> fullAttributes() {
    Map<String, String> attrs = new HashMap<>();
    attrs.put(CamelliaInstanceAttributes.BACKEND_URL, BACKEND_URL);
    attrs.put(CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL, ADMIN_URL);
    attrs.put(CamelliaInstanceAttributes.CAMELLIA_ADMIN_API_KEY, ADMIN_API_KEY);
    attrs.put(CamelliaInstanceAttributes.HELPER_PASSWORD, HELPER_PASSWORD);
    return attrs;
  }

  private static InstanceHandle handleWith(Map<String, String> attributes) {
    return handleWith(PROXY_ENDPOINT, attributes);
  }

  private static InstanceHandle handleWith(String endpoint, Map<String, String> attributes) {
    return new InstanceHandle(
        INSTANCE_NAME,
        "redis-pinned",
        "8",
        endpoint,
        null,
        new SlotCredentials("default", "secret123", null),
        attributes);
  }

  @BeforeEach
  void setUp() {
    jedis = mock(Jedis.class);
    when(jedis.aclGenPass()).thenReturn(UT_ACL_GEN_PASS);
    adminClient = mock(CamelliaAdminClient.class);
    instanceHandle = handleWith(fullAttributes());
    instance =
        new InstanceDescriptor(
            INSTANCE_NAME,
            "redis-pinned",
            "8",
            PROXY_ENDPOINT,
            null,
            true,
            0L,
            16,
            "LOCAL",
            null,
            null);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("redis-pinned", INSTANCE_NAME)).thenReturn(instanceHandle);
    snapshotStore = new InMemorySnapshotStore();
    driver =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> jedis,
            h -> adminClient);
    driverLogger = (Logger) LoggerFactory.getLogger(RedisPinnedSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    driverLogger.detachAppender(logEvents);
  }

  @Test
  void categoryId_isRedisPinned() {
    assertThat(driver.categoryId()).isEqualTo("redis-pinned");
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
  void supportsAgent_isFalse() {
    assertThat(driver.supportsAgent()).isFalse();
  }

  @Test
  void maxCapacity_is16Dbs() {
    assertThat(driver.maxCapacity()).isEqualTo(16);
  }

  @Test
  void supportedVersions_isRedis8() {
    assertThat(driver.supportedVersions()).containsExactly("8");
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
    assertThat(driver.pickResourceSlot(List.of("3", "15", "7")).getAsInt()).isZero();
    assertThat(driver.pickResourceSlot(List.of("0", "1", "3")).getAsInt()).isEqualTo(2);
  }

  @Test
  void pickResourceSlot_all16Occupied_returnsEmpty() {
    List<String> all = new ArrayList<>();
    for (int i = 0; i < 16; i++) {
      all.add(String.valueOf(i));
    }
    assertThat(driver.pickResourceSlot(all)).isEmpty();
  }

  @Test
  void pickResourceSlot_nonNumericResourceName_throwsNumberFormat() {
    assertThatThrownBy(() -> driver.pickResourceSlot(List.of("0", "redis-pinned-db-slot-x")))
        .isInstanceOf(NumberFormatException.class);
  }

  @Test
  void acquire_runsSpec7Sequence_inOrder() {
    AcquireResult out = driver.acquire(shell("s-acq-1", "3"));

    assertThat(out.credentials()).isNotNull();
    assertThat(out.credentials().username()).isEqualTo("slot-s-acq-1");
    assertThat(out.credentials().password()).isEqualTo(UT_ACL_GEN_PASS);
    assertThat(out.resourceName()).isEqualTo("3");
    assertThat(out.connection()).isInstanceOf(RedisPinnedConnection.class);
    RedisPinnedConnection connection = (RedisPinnedConnection) out.connection();
    assertThat(connection.scheme()).isEqualTo("redis");
    assertThat(connection.host()).isEqualTo("127.0.0.1");
    assertThat(connection.port()).isEqualTo(1);
    assertThat(connection.db()).isEqualTo(3);

    ArgumentCaptor<String[]> helperRules = ArgumentCaptor.forClass(String[].class);
    ArgumentCaptor<String[]> slotRules = ArgumentCaptor.forClass(String[].class);
    ArgumentCaptor<RoutePut> route = ArgumentCaptor.forClass(RoutePut.class);
    ArgumentCaptor<String> probeKey = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> probeValue = ArgumentCaptor.forClass(String.class);
    InOrder order = inOrder(jedis, adminClient);
    order.verify(jedis).aclSetUser(eq("kailash-db-mover"), helperRules.capture());
    order.verify(jedis).select(3);
    order.verify(jedis).flushDB();
    order.verify(jedis).aclGenPass();
    order.verify(jedis).aclSetUser(eq("slot-s-acq-1"), slotRules.capture());
    order.verify(adminClient).putRoute(eq("s-acq-1"), route.capture());
    order.verify(jedis).set(probeKey.capture(), probeValue.capture());
    order
        .verify(adminClient)
        .validate(eq("s-acq-1"), eq(probeKey.getValue()), eq(probeValue.getValue()));
    order.verify(jedis).del(probeKey.getValue());

    assertThat(helperRules.getValue())
        .containsExactly(
            "reset", "on", ">" + HELPER_PASSWORD, "resetkeys", "resetchannels", "+select", "+ping");

    assertThat(route.getValue())
        .isEqualTo(
            new RoutePut(
                BACKEND_URL,
                3,
                "slot-s-acq-1",
                UT_ACL_GEN_PASS,
                "kailash-db-mover",
                HELPER_PASSWORD));
  }

  @Test
  void acquire_slotAclRules_completeContract_pingRetained() {
    driver.acquire(shell("s-rules", "5"));

    ArgumentCaptor<String[]> rules = ArgumentCaptor.forClass(String[].class);
    verify(jedis).aclSetUser(eq("slot-s-rules"), rules.capture());
    assertThat(rules.getValue())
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

            "&1|s-rules|*");

    assertThat(rules.getValue()).doesNotContain("-ping");
  }

  @Test
  void slotAclRules_channelPattern_usesCommonSlotPrefix() {
    assertThat(RedisPinnedSlotDriver.slotAclRules("s-pfx", "pw")).contains("&1|s-pfx|*");
  }

  @Test
  void acquire_rejectsRequestedCredentials() {
    ShellSpec spec =
        new ShellSpec(null, null, new SlotCredentials("u1", "p1", null), null, null, null);
    assertThatThrownBy(
            () -> driver.acquire(new ShellRequest("s-rc", "3", null, spec, instanceHandle)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requestedCredentials");
    verify(jedis, never()).select(anyInt());
  }

  @Test
  void acquire_rejectsPrecreateResourceOverride() {
    ShellSpec spec = new ShellSpec(null, Boolean.TRUE, null, null, null, null);
    assertThatThrownBy(
            () -> driver.acquire(new ShellRequest("s-pc", "3", null, spec, instanceHandle)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource");
    verify(jedis, never()).select(anyInt());
  }

  @Test
  void registeredAddress_malformedEndpoint_throwsBadRequest() {
    InstanceHandle badScheme = handleWith("ftp://127.0.0.1:1", fullAttributes());
    assertThatThrownBy(() -> RedisPinnedSlotDriver.registeredAddress(badScheme))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid redis-pinned instance endpoint")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);

    InstanceHandle missingPort = handleWith("redis://127.0.0.1", fullAttributes());
    assertThatThrownBy(() -> RedisPinnedSlotDriver.registeredAddress(missingPort))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registered form is redis://<host>:<port>")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void acquire_missingAttributes_failsFastBeforeTouchingAnything() {
    for (String key :
        List.of(
            CamelliaInstanceAttributes.BACKEND_URL,
            CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL,
            CamelliaInstanceAttributes.CAMELLIA_ADMIN_API_KEY,
            CamelliaInstanceAttributes.HELPER_PASSWORD)) {
      Map<String, String> attrs = fullAttributes();
      attrs.remove(key);
      InstanceHandle broken = handleWith(attrs);
      ShellRequest req = new ShellRequest("s-attr", "3", null, emptyShellSpec(), broken);
      assertThatThrownBy(() -> driver.acquire(req))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining(key);
    }
    verify(jedis, never()).select(anyInt());
    verify(adminClient, never()).putRoute(anyString(), any(RoutePut.class));
  }

  @Test
  void acquire_putRouteFails_cleansUpSlotUserAndDb() {
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-put -> 502: refused"))
        .when(adminClient)
        .putRoute(anyString(), any(RoutePut.class));

    assertThatThrownBy(() -> driver.acquire(shell("s-put", "4")))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    verify(adminClient).deleteRoute("s-put");
    verify(jedis).aclDelUser("slot-s-put");

    verify(jedis, times(2)).flushDB();
  }

  @Test
  void acquire_validateFails_cleansUpRouteUserAndDb() {
    doThrow(new CamelliaAdminBackendException("POST /admin/routes/s-val/validate -> 502"))
        .when(adminClient)
        .validate(anyString(), anyString(), anyString());

    assertThatThrownBy(() -> driver.acquire(shell("s-val", "7")))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);

    verify(adminClient).deleteRoute("s-val");
    verify(jedis).aclDelUser("slot-s-val");
    verify(jedis, times(2)).flushDB();
  }

  @Test
  void acquire_factoryFails_propagatesRaw() {
    RedisPinnedSlotDriver unreachable =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> {
              throw new JedisConnectionException("connection refused");
            },
            h -> adminClient);

    assertThatThrownBy(() -> unreachable.acquire(shell("s-unreach", "2")))
        .isInstanceOf(JedisConnectionException.class)
        .hasMessageContaining("connection refused");
    verify(adminClient, never()).putRoute(anyString(), any(RoutePut.class));
  }

  @Test
  void acquire_productionFactories_refusedBackend_propagatesRaw() {
    Map<String, String> attrs = new HashMap<>(fullAttributes());
    attrs.put(CamelliaInstanceAttributes.BACKEND_URL, "redis://127.0.0.1:1");
    InstanceHandle refused = handleWith(attrs);
    RedisPinnedSlotDriver production =
        new RedisPinnedSlotDriver(catalog, snapshotStore, new RedisPinnedPluginProperties());

    assertThatThrownBy(
            () ->
                production.acquire(
                    new ShellRequest("s-prod", "2", null, emptyShellSpec(), refused)))
        .isInstanceOf(JedisConnectionException.class);
    verify(adminClient, never()).putRoute(anyString(), any(RoutePut.class));
  }

  @Test
  void acquire_productionFactory_missingAdminCredentials_failsFast() {
    InstanceHandle noAdmin =
        new InstanceHandle(
            INSTANCE_NAME, "redis-pinned", "8", PROXY_ENDPOINT, null, null, fullAttributes());
    RedisPinnedSlotDriver production =
        new RedisPinnedSlotDriver(catalog, snapshotStore, new RedisPinnedPluginProperties());

    assertThatThrownBy(
            () ->
                production.acquire(
                    new ShellRequest("s-noadmin", "2", null, emptyShellSpec(), noAdmin)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("adminCredentials");
    verify(adminClient, never()).putRoute(anyString(), any(RoutePut.class));
  }

  @Test
  void acquire_aclPersistDeclared_savesAclAfterEachWrite() {
    Map<String, String> attrs = fullAttributes();
    attrs.put(CamelliaInstanceAttributes.ACL_PERSIST, "true");
    InstanceHandle persisting = handleWith(attrs);
    RedisPinnedSlotDriver persistDriver =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> jedis,
            h -> adminClient);

    persistDriver.acquire(new ShellRequest("s-persist", "3", null, emptyShellSpec(), persisting));

    verify(jedis, times(2)).aclSave();
  }

  @Test
  void acquire_aclPersistAbsent_neverSavesAcl() {
    driver.acquire(shell("s-nopersist", "3"));
    verify(jedis, never()).aclSave();
  }

  @Test
  void acquire_aclPersist_failureCleanup_savesAfterDelUser() {
    Map<String, String> attrs = fullAttributes();
    attrs.put(CamelliaInstanceAttributes.ACL_PERSIST, "true");
    InstanceHandle persisting = handleWith(attrs);
    RedisPinnedSlotDriver persistDriver =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> jedis,
            h -> adminClient);
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-pfail -> 502: refused"))
        .when(adminClient)
        .putRoute(eq("s-pfail"), any(RoutePut.class));

    assertThatThrownBy(
            () ->
                persistDriver.acquire(
                    new ShellRequest("s-pfail", "3", null, emptyShellSpec(), persisting)))
        .isInstanceOf(InternalErrorException.class);

    verify(jedis).aclDelUser("slot-s-pfail");
    verify(jedis, times(3)).aclSave();
  }

  @Test
  void acquire_aclPersistAbsent_failureCleanup_neverSaves() {
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-npfail -> 502: refused"))
        .when(adminClient)
        .putRoute(eq("s-npfail"), any(RoutePut.class));

    assertThatThrownBy(() -> driver.acquire(shell("s-npfail", "3")))
        .isInstanceOf(InternalErrorException.class);

    verify(jedis).aclDelUser("slot-s-npfail");
    verify(jedis, never()).aclSave();
  }

  @Test
  void acquire_failureCleanup_aclSaveAlsoFails_warnsAndRethrowsOriginal() {
    Map<String, String> attrs = fullAttributes();
    attrs.put(CamelliaInstanceAttributes.ACL_PERSIST, "true");
    InstanceHandle persisting = handleWith(attrs);
    RedisPinnedSlotDriver persistDriver =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> jedis,
            h -> adminClient);
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-savefail -> 502: refused"))
        .when(adminClient)
        .putRoute(eq("s-savefail"), any(RoutePut.class));

    when(jedis.aclSave())
        .thenReturn("OK")
        .thenReturn("OK")
        .thenThrow(new RuntimeException("ACL SAVE refused"));

    assertThatThrownBy(
            () ->
                persistDriver.acquire(
                    new ShellRequest("s-savefail", "3", null, emptyShellSpec(), persisting)))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class);
  }

  @Test
  void acquire_failureCleanup_routeDeleteAlsoFails_warnsAndRethrowsOriginal() {
    doThrow(new CamelliaAdminBackendException("POST /admin/routes/s-rdfail/validate -> 502"))
        .when(adminClient)
        .validate(eq("s-rdfail"), anyString(), anyString());
    doThrow(new CamelliaAdminBackendException("DELETE /admin/routes/s-rdfail -> 503"))
        .when(adminClient)
        .deleteRoute("s-rdfail");

    assertThatThrownBy(() -> driver.acquire(shell("s-rdfail", "5")))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class);

    verify(adminClient).deleteRoute("s-rdfail");
    verify(jedis).aclDelUser("slot-s-rdfail");
  }

  @Test
  void acquire_failureCleanup_flushAlsoFails_warnsAndRethrowsOriginal() {
    doThrow(new CamelliaAdminBackendException("PUT /admin/routes/s-flushfail -> 502: refused"))
        .when(adminClient)
        .putRoute(eq("s-flushfail"), any(RoutePut.class));

    when(jedis.flushDB())
        .thenReturn("OK")
        .thenThrow(new JedisConnectionException("connection reset"));

    assertThatThrownBy(() -> driver.acquire(shell("s-flushfail", "3")))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class);
  }

  @Test
  void deprovision_deletesRouteThenUserThenFlushes_helperUntouched() {
    driver.deprovision(shell("s-dep", "6"));

    InOrder order = inOrder(adminClient, jedis);
    order.verify(adminClient).deleteRoute("s-dep");
    order.verify(jedis).aclDelUser("slot-s-dep");
    order.verify(jedis).select(6);
    order.verify(jedis).flushDB();

    verify(jedis, never()).aclDelUser("kailash-db-mover");
  }

  @Test
  void deprovision_placeholderResourceName_stillCleansRouteAndUser() {
    assertThatThrownBy(() -> driver.deprovision(shell("s-orphan", "redis-pinned-db-s-orphan")))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("parse failed");

    verify(adminClient).deleteRoute("s-orphan");
    verify(jedis).aclDelUser("slot-s-orphan");
    verify(jedis, never()).flushDB();
  }

  @Test
  void deprovision_deleteRouteFails_bestEffortUserCleanupAndRethrow() {
    doThrow(new CamelliaAdminBackendException("DELETE /admin/routes/s-deproute -> 502"))
        .when(adminClient)
        .deleteRoute("s-deproute");

    assertThatThrownBy(() -> driver.deprovision(shell("s-deproute", "6")))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);

    verify(jedis).aclDelUser("slot-s-deproute");
    verify(jedis, never()).flushDB();
  }

  @Test
  void deprovision_aclPersist_savesAfterDelUser() {
    Map<String, String> attrs = fullAttributes();
    attrs.put(CamelliaInstanceAttributes.ACL_PERSIST, "true");
    InstanceHandle persisting = handleWith(attrs);
    RedisPinnedSlotDriver persistDriver =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> jedis,
            h -> adminClient);

    persistDriver.deprovision(new ShellRequest("s-depp", "6", null, emptyShellSpec(), persisting));

    verify(jedis).aclSave();
  }

  @Test
  void deprovision_corruptResourceName_aclPersist_savesAfterQuietDelUser() {
    Map<String, String> attrs = fullAttributes();
    attrs.put(CamelliaInstanceAttributes.ACL_PERSIST, "true");
    InstanceHandle persisting = handleWith(attrs);
    RedisPinnedSlotDriver persistDriver =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> jedis,
            h -> adminClient);

    assertThatThrownBy(
            () ->
                persistDriver.deprovision(
                    new ShellRequest(
                        "s-corrupt-save",
                        "redis-pinned-db-not-a-number",
                        null,
                        emptyShellSpec(),
                        persisting)))
        .isInstanceOf(SystemException.class);

    verify(jedis).aclDelUser("slot-s-corrupt-save");
    verify(jedis).aclSave();
  }

  @Test
  void deprovision_aclPersist_saveFails_retriesSaveQuietlyThenRethrows() {
    Map<String, String> attrs = fullAttributes();
    attrs.put(CamelliaInstanceAttributes.ACL_PERSIST, "true");
    InstanceHandle persisting = handleWith(attrs);
    RedisPinnedSlotDriver persistDriver =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> jedis,
            h -> adminClient);
    when(jedis.aclSave()).thenThrow(new RuntimeException("ACL SAVE refused"));

    assertThatThrownBy(
            () ->
                persistDriver.deprovision(
                    new ShellRequest("s-savefail2", "6", null, emptyShellSpec(), persisting)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);

    verify(jedis, times(2)).aclDelUser("slot-s-savefail2");
    verify(jedis, times(2)).aclSave();
  }

  @Test
  void deprovision_corruptResourceName_cleanupChannelAlsoFails_rethrowsOriginal() {
    RedisPinnedSlotDriver brokenChannel =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> {
              throw new JedisConnectionException("cleanup channel gone");
            },
            h -> adminClient);

    assertThatThrownBy(
            () -> brokenChannel.deprovision(shell("s-corrupt2", "redis-pinned-db-s-corrupt2")))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("parse failed");
  }

  @Test
  void deprovision_delUserAlsoFails_quietWarn_thenRethrowOriginal() {
    doThrow(new CamelliaAdminBackendException("DELETE /admin/routes/s-dd -> 502"))
        .when(adminClient)
        .deleteRoute("s-dd");
    doThrow(new JedisConnectionException("connection reset")).when(jedis).aclDelUser("slot-s-dd");

    assertThatThrownBy(() -> driver.deprovision(shell("s-dd", "6")))
        .isInstanceOf(InternalErrorException.class)
        .hasCauseInstanceOf(CamelliaAdminBackendException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.DEPROVISION_FAILED);
  }

  @Test
  void deprovision_resourceNameOutOfRange_failsFast() {
    assertThatThrownBy(() -> driver.deprovision(shell("s-range-hi", "16")))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("out of range");
    assertThatThrownBy(() -> driver.deprovision(shell("s-range-neg", "-1")))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("out of range");
  }

  @Test
  void provision_nullSeed_isNoOp() {
    driver.provision(seedReq("s-prov-null", "3"), null);
    verify(jedis, never()).select(anyInt());
    verify(jedis, never()).set(any(byte[].class), any(byte[].class));
  }

  @Test
  void provision_nonPinnedPayload_throws() {
    assertThatThrownBy(() -> driver.provision(seedReq("s-prov-bad", "3"), mock(SeedPayload.class)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("RedisPinnedSeedPayload");
  }

  @Test
  void provision_unreachableProxy_throwsDirectly() {
    RedisPinnedSeedPayload payload =
        new RedisPinnedSeedPayload(
            List.of(new RedisPinnedSeedSpec.SeedEntry("prov:k1", "v1".getBytes(), null)));
    SeedRequest unreachable =
        new SeedRequest(
            "s-prov-fail",
            "3",
            new SlotCredentials("slot-s-prov-fail", "pw", null),
            new RedisPinnedConnection("redis", "127.0.0.1", 1, 3),
            instanceHandle);

    assertThatThrownBy(() -> driver.provision(unreachable, payload))
        .isInstanceOf(InternalErrorException.class);
    verify(jedis, never()).select(anyInt());
  }

  @Test
  void snapshot_scansDumpsAndStoresViaCodec() {
    stubScanOnePage("snap:key1", "snap:key2");
    when(jedis.dump("snap:key1")).thenReturn(new byte[] {1, 2, 3});
    when(jedis.dump("snap:key2")).thenReturn(new byte[] {4, 5});
    when(jedis.pttl(anyString())).thenReturn(-1L);

    String ref = driver.snapshot(shell("s-snap", "5"));

    assertThat(ref).startsWith("redis-pinned-snap-");
    Map<String, KeySnapshot> decoded = RedisSnapshotCodec.decode(snapshotStore.load(ref));
    assertThat(decoded).hasSize(2);
    verify(jedis).select(5);
  }

  @Test
  void snapshot_overLimit_failsFast() {
    RedisPinnedPluginProperties low = new RedisPinnedPluginProperties();
    low.setSnapshotMaxBytes(16L);
    RedisPinnedSlotDriver lowDriver =
        new RedisPinnedSlotDriver(catalog, snapshotStore, low, h -> jedis, h -> adminClient);
    stubScanOnePage("big:key1", "small:key2");
    when(jedis.dump("big:key1")).thenReturn(new byte[100]);
    when(jedis.dump("small:key2")).thenReturn(new byte[4]);
    when(jedis.pttl(anyString())).thenReturn(-1L);

    assertThatThrownBy(() -> lowDriver.snapshot(shell("s-snap-limit", "5")))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("not silently truncated")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    verify(jedis, times(1)).dump(anyString());
  }

  @Test
  void restore_unknownRef_throwsBadRequest() {
    assertThatThrownBy(() -> driver.restoreSameNamespace(shell("s-restore-404", "5"), "nope"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist");
  }

  @Test
  void restore_storeIoFailure_throwsRestoreFailed() {
    SnapshotStore brokenStore = mock(SnapshotStore.class);
    when(brokenStore.load(anyString())).thenThrow(new SnapshotStoreException("disk io"));
    RedisPinnedSlotDriver brokenDriver =
        new RedisPinnedSlotDriver(
            catalog, brokenStore, new RedisPinnedPluginProperties(), h -> jedis, h -> adminClient);

    assertThatThrownBy(
            () -> brokenDriver.restoreSameNamespace(shell("s-restore-io", "5"), "ref-io"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_success_restoresEntriesWithTtlSemantics() {
    stubScanOnePage("rk:no-ttl", "rk:with-ttl");
    when(jedis.dump("rk:no-ttl")).thenReturn(new byte[] {1});
    when(jedis.dump("rk:with-ttl")).thenReturn(new byte[] {2});
    when(jedis.pttl("rk:no-ttl")).thenReturn(-1L);
    when(jedis.pttl("rk:with-ttl")).thenReturn(5000L);
    String ref = driver.snapshot(shell("s-restore-ok", "5"));

    driver.restoreSameNamespace(shell("s-restore-ok", "5"), ref);

    verify(jedis).restore(eq("rk:no-ttl"), eq(0L), eq(new byte[] {1}), any(RestoreParams.class));
    verify(jedis)
        .restore(eq("rk:with-ttl"), eq(5000L), eq(new byte[] {2}), any(RestoreParams.class));

    verify(jedis, times(1)).flushDB();
  }

  @Test
  void snapshot_pttlMinusTwo_keySkipped_notResurrected() {
    stubScanOnePage("rk:vanished", "rk:alive");
    when(jedis.dump(anyString())).thenReturn(new byte[] {1});
    when(jedis.pttl("rk:vanished")).thenReturn(-2L);
    when(jedis.pttl("rk:alive")).thenReturn(-1L);

    String ref = driver.snapshot(shell("s-snap-gone", "5"));

    Map<String, KeySnapshot> decoded = RedisSnapshotCodec.decode(snapshotStore.load(ref));
    assertThat(decoded).containsOnlyKeys("rk:alive");
    assertThat(decoded.get("rk:alive").ttlMillis()).isEqualTo(-1L);
  }

  @Test
  void restore_zeroTtlEntry_skipped_notResurrectedAsNeverExpiring() {
    Map<String, KeySnapshot> entries = new LinkedHashMap<>();
    entries.put("rk:zero", new KeySnapshot(new byte[] {1}, 0L));
    entries.put("rk:positive", new KeySnapshot(new byte[] {2}, 3000L));
    snapshotStore.save("redis-pinned-snap-zero", RedisSnapshotCodec.encode(entries));

    driver.restoreSameNamespace(shell("s-restore-zero", "5"), "redis-pinned-snap-zero");

    verify(jedis, never())
        .restore(eq("rk:zero"), anyLong(), any(byte[].class), any(RestoreParams.class));
    verify(jedis)
        .restore(eq("rk:positive"), eq(3000L), eq(new byte[] {2}), any(RestoreParams.class));
  }

  @Test
  void snapshot_scanFails_wrapsSnapshotFailed() {
    when(jedis.scan(anyString(), any(ScanParams.class)))
        .thenThrow(new JedisConnectionException("backend gone"));

    assertThatThrownBy(() -> driver.snapshot(shell("s-snap-err", "5")))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void restore_corruptPayload_throwsRestoreFailed() {
    snapshotStore.save("redis-pinned-snap-corrupt", new byte[] {1, 2, 3});
    assertThatThrownBy(
            () ->
                driver.restoreSameNamespace(
                    shell("s-restore-bad", "5"), "redis-pinned-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_flushesThenRestoresWithReplace_failureCleansToEmptyShell() {
    stubScanOnePage("rk:1");
    when(jedis.dump("rk:1")).thenReturn(new byte[] {9});
    when(jedis.pttl("rk:1")).thenReturn(5000L);
    String ref = driver.snapshot(shell("s-restore-1", "5"));

    when(jedis.restore(anyString(), anyLong(), any(byte[].class), any(RestoreParams.class)))
        .thenThrow(new RuntimeException("BUSYKEY"));

    assertThatThrownBy(() -> driver.restoreSameNamespace(shell("s-restore-1", "5"), ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    verify(jedis, times(2)).flushDB();
    ArgumentCaptor<RestoreParams> params = ArgumentCaptor.forClass(RestoreParams.class);
    verify(jedis).restore(eq("rk:1"), eq(5000L), eq(new byte[] {9}), params.capture());
    assertThat(params.getValue())
        .usingRecursiveComparison()
        .isEqualTo(RestoreParams.restoreParams().replace());
  }

  @Test
  void restore_seedStepOverloads_areExplicitNoOp() {
    SeedRequest seed = seedReq("s-restore-noop", "5");
    driver.restoreSameNamespace(seed, "any-ref");
    driver.restoreCrossNamespace(seed, "any-ref");
    verify(jedis, never()).select(anyInt());
    verify(jedis, never()).flushDB();
  }

  @Test
  void probeHealth_unreachableProxy_returnsDownWithReason() {
    ProbeResult.HealthProbe result = driver.probeHealth(slot("s-health", "3"));

    assertThat(result.healthDetail()).contains("SET/DEL via proxy failed");
  }

  @Test
  void probeHealth_instanceNotRegistered_propagatesIllegalState() {
    when(catalog.require("redis-pinned", INSTANCE_NAME))
        .thenThrow(new IllegalStateException("instance not registered"));
    assertThatThrownBy(() -> driver.probeHealth(slot("s-health-unreg", "3")))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void probeHealth_slotWithoutCredentials_throwsInternalError() {
    Slot noCreds =
        new Slot(
            "s-nocred",
            "redis-pinned",
            "3",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            false,
            instance);
    assertThatThrownBy(() -> driver.probeHealth(noCreds))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no slot credentials");
  }

  @Test
  void probeStats_returnsDbSize() {
    when(jedis.dbSize()).thenReturn(42L);
    ProbeResult.StatsProbe stats = driver.probeStats(slot("s-stats", "9"));
    assertThat(stats.docCount()).isEqualTo(42L);
    assertThat(stats.extra()).containsEntry("dbIndex", 9);
  }

  @Test
  void probeStats_failure_returnsSentinel() {
    when(jedis.dbSize()).thenThrow(new RuntimeException("redis down"));
    ProbeResult.StatsProbe stats = driver.probeStats(slot("s-stats-err", "9"));
    assertThat(stats.docCount()).isEqualTo(-1L);
    assertThat(stats.sizeBytes()).isEqualTo("unknown");
  }

  @Test
  void probeStats_slotWithoutBoundInstance_propagatesInternalError() {
    Slot noInstance =
        new Slot(
            "s-noinst",
            "redis-pinned",
            "3",
            new RedisPinnedConnection("redis", "127.0.0.1", 1, 3),
            null,
            new SlotCredentials("slot-s-noinst", "pw", null),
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
  void probeInstanceHealth_bothPointsUp_returnsUp() throws Exception {
    when(jedis.ping()).thenReturn("PONG");
    try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      InstanceHandle handle =
          new InstanceHandle(
              INSTANCE_NAME,
              "redis-pinned",
              "8",
              "redis://127.0.0.1:" + ss.getLocalPort(),
              null,
              new SlotCredentials("default", "secret123", null),
              fullAttributes());
      InstanceHealth health = driver.probeInstanceHealth(handle);
      assertThat(health.up()).isTrue();
      assertThat(health.detail()).contains("proxy").contains("PING ok");
    }
  }

  @Test
  void probeInstanceHealth_proxyPortDown_returnsDown() {
    InstanceHealth health = driver.probeInstanceHealth(instanceHandle);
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
  void probeInstanceHealth_backendPingFails_returnsDown() throws Exception {
    when(jedis.ping()).thenThrow(new RuntimeException("backend refused"));
    try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      InstanceHandle handle =
          new InstanceHandle(
              INSTANCE_NAME,
              "redis-pinned",
              "8",
              "redis://127.0.0.1:" + ss.getLocalPort(),
              null,
              new SlotCredentials("default", "secret123", null),
              fullAttributes());
      InstanceHealth health = driver.probeInstanceHealth(handle);
      assertThat(health.up()).isFalse();
      assertThat(health.detail()).contains("PING failed");

      List<ILoggingEvent> warns =
          logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
      assertThat(warns).hasSize(1);
      assertThat(warns.get(0).getFormattedMessage())
          .contains("instance probe failed")
          .contains(INSTANCE_NAME)
          .contains("backend refused");
      assertThat(warns.get(0).getThrowableProxy()).isNotNull();
    }
  }

  @Test
  void probeInstanceHealth_badRequestCredentials_propagates() throws Exception {
    RedisPinnedSlotDriver broken =
        new RedisPinnedSlotDriver(
            catalog,
            snapshotStore,
            new RedisPinnedPluginProperties(),
            h -> {
              throw new BadRequestException(
                  KailashErrorCode.INVALID_ARGUMENT,
                  "redis-pinned instance adminCredentials must carry username+password: instance "
                      + INSTANCE_NAME);
            },
            h -> adminClient);
    try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      InstanceHandle handle =
          new InstanceHandle(
              INSTANCE_NAME,
              "redis-pinned",
              "8",
              "redis://127.0.0.1:" + ss.getLocalPort(),
              null,
              new SlotCredentials("default", "secret123", null),
              fullAttributes());

      assertThatThrownBy(() -> broken.probeInstanceHealth(handle))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("must carry username+password");
    }
  }

  @Test
  void probeLogs_returnsEmptyPage() {
    ProbeResult.LogsProbe logs = driver.probeLogs(shell("s-logs", "3"), 0, 10, null);
    assertThat(logs.entries()).isEmpty();
    assertThat(logs.total()).isZero();
  }

  @Test
  void reconcile_allConsistent_reportsNothing() {
    when(adminClient.getRoutes()).thenReturn(List.of(new RouteSummary("s-ok-1", 3, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover", "slot-s-ok-1"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-ok-1", "3")));

    assertThat(result.missingResourceSlotIds()).isEmpty();
    assertThat(result.deletedRouteSlotIds()).isEmpty();
    assertThat(result.deletedAclUsernames()).isEmpty();
    assertThat(result.helperUserRestored()).isFalse();
    verify(adminClient, never()).deleteRoute(anyString());
    verify(jedis, never()).aclDelUser(anyString());
    verify(jedis, never()).flushDB();

    verify(jedis).aclSetUser(eq("kailash-db-mover"), any(String[].class));
  }

  @Test
  void reconcile_activeSlotRouteMissing_reportsIt() {
    when(adminClient.getRoutes()).thenReturn(List.of());
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-missing", "3")));

    assertThat(result.missingResourceSlotIds()).containsExactly("s-missing");
  }

  @Test
  void reconcile_activeSlotRouteNotLoaded_reportsIt() {
    when(adminClient.getRoutes()).thenReturn(List.of(new RouteSummary("s-notloaded", 3, false)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover", "slot-s-notloaded"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-notloaded", "3")));

    assertThat(result.missingResourceSlotIds()).containsExactly("s-notloaded");
  }

  @Test
  void reconcile_activeSlotAclUserDeleted_reportsIt() {
    when(adminClient.getRoutes()).thenReturn(List.of(new RouteSummary("s-noacl", 3, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-noacl", "3")));

    assertThat(result.missingResourceSlotIds()).containsExactly("s-noacl");
  }

  @Test
  void reconcile_orphanRoutes_deleted_dbFlushGuarded() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(
                new RouteSummary("s-live", 3, true),
                new RouteSummary("s-dead-1", 5, true),
                new RouteSummary("s-dead-2", 3, true)))
    ;
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover", "slot-s-live"));

    ReconcileResult result =
        driver.reconcile(instanceHandle, List.of(slot("s-live", "3"), slot("s-reused", "5")));

    assertThat(result.deletedRouteSlotIds()).containsExactlyInAnyOrder("s-dead-1", "s-dead-2");
    verify(adminClient).deleteRoute("s-dead-1");
    verify(adminClient).deleteRoute("s-dead-2");

    verify(jedis, never()).flushDB();
  }

  @Test
  void reconcile_orphanAclUsers_deleted() {
    when(adminClient.getRoutes()).thenReturn(List.of());
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash-db-mover", "slot-s-gone", "slot-s-live"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-live", "3")));

    assertThat(result.deletedAclUsernames()).containsExactly("slot-s-gone");
    verify(jedis).aclDelUser("slot-s-gone");

    verify(jedis, never()).aclDelUser("kailash-db-mover");
  }

  @Test
  void reconcile_helperAbsent_recreatesAndFlagsRestored() {
    when(adminClient.getRoutes()).thenReturn(List.of());
    when(jedis.aclUsers()).thenReturn(List.of("default"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of());

    assertThat(result.helperUserRestored()).isTrue();
    ArgumentCaptor<String[]> rules = ArgumentCaptor.forClass(String[].class);
    verify(jedis).aclSetUser(eq("kailash-db-mover"), rules.capture());
    assertThat(rules.getValue())
        .containsExactly(
            "reset", "on", ">" + HELPER_PASSWORD, "resetkeys", "resetchannels", "+select", "+ping");
  }

  @Test
  void reconcile_routeSourceUnreadable_abortsRound() {
    when(adminClient.getRoutes())
        .thenThrow(new CamelliaAdminBackendException("GET /admin/routes -> -1: unreachable"));

    assertThatThrownBy(() -> driver.reconcile(instanceHandle, List.of(slot("s-abort", "3"))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("reconcile aborted");

    verify(adminClient, never()).deleteRoute(anyString());
    verify(jedis, never()).aclDelUser(anyString());
  }

  @Test
  void reconcile_aclSourceUnreadable_abortsRound() {
    when(adminClient.getRoutes()).thenReturn(List.of());
    when(jedis.aclUsers()).thenThrow(new JedisConnectionException("backend gone"));

    assertThatThrownBy(() -> driver.reconcile(instanceHandle, List.of(slot("s-abort2", "3"))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("reconcile cleanup failed midway");
    verify(adminClient, never()).deleteRoute(anyString());
  }

  @Test
  void reconcile_jedisLevelFailureDuringCleanup_wrapsMidwayInternalError() {
    when(adminClient.getRoutes()).thenReturn(List.of(new RouteSummary("s-ghost", 3, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "slot-s-ghost"));
    doThrow(new JedisConnectionException("connection reset"))
        .when(jedis)
        .aclDelUser("slot-s-ghost");

    assertThatThrownBy(() -> driver.reconcile(instanceHandle, List.of()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("reconcile cleanup failed midway");
  }

  @Test
  void reconcile_flushesFreeOrphanRouteDb_whenAllResourceNamesParseable() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(
                new RouteSummary("s-live", 3, true),
                new RouteSummary("s-orphan-db", 7, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-live", "3")));

    assertThat(result.deletedRouteSlotIds()).containsExactly("s-orphan-db");

    verify(jedis).select(7);
    verify(jedis).flushDB();
    verify(jedis, never()).select(3);
  }

  @Test
  void reconcile_corruptResourceNamePresent_orphanRouteCleanupDeferred_thisRound() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(new RouteSummary("s-live", 3, true), new RouteSummary("s-orphan-db", 7, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover"));
    Slot corruptSlot =
        new Slot(
            "s-corrupt",
            "redis-pinned",
            "redis-pinned-db-not-a-number",
            new RedisPinnedConnection("redis", "127.0.0.1", 1, null),
            null,
            new SlotCredentials("slot-s-corrupt", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            false,
            instance);

    ReconcileResult result =
        driver.reconcile(instanceHandle, List.of(slot("s-live", "3"), corruptSlot));

    assertThat(result.deletedRouteSlotIds()).isEmpty();
    verify(jedis, never()).select(anyInt());
    verify(jedis, never()).flushDB();
    verify(adminClient, never()).deleteRoute(anyString());
  }

  @Test
  void reconcile_nullResourceName_orphanRouteCleanupDeferred_thisRound() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(new RouteSummary("s-live", 3, true), new RouteSummary("s-orphan-db", 7, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover"));

    ReconcileResult result =
        driver.reconcile(instanceHandle, List.of(slot("s-live", "3"), slot("s-null", null)));

    assertThat(result.deletedRouteSlotIds()).isEmpty();
    verify(jedis, never()).select(anyInt());
    verify(jedis, never()).flushDB();
    verify(adminClient, never()).deleteRoute(anyString());
  }

  @Test
  void reconcile_outOfRangeResourceName_orphanRouteCleanupDeferred_thisRound() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(new RouteSummary("s-live", 3, true), new RouteSummary("s-orphan-db", 7, true)));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover"));

    ReconcileResult result =
        driver.reconcile(instanceHandle, List.of(slot("s-live", "3"), slot("s-oob", "16")));

    assertThat(result.deletedRouteSlotIds()).isEmpty();
    verify(jedis, never()).select(anyInt());
    verify(jedis, never()).flushDB();
    verify(adminClient, never()).deleteRoute(anyString());
  }

  @Test
  void reconcile_corruptRowGone_orphanDbFlush_resumesNextRound() {
    StatefulCamelliaAdminFake admin = new StatefulCamelliaAdminFake();
    admin.seed(new RouteSummary("s-live", 3, true));
    admin.seed(new RouteSummary("s-orphan-db", 7, true));
    when(jedis.aclUsers()).thenReturn(List.of("default", "kailash-db-mover"));
    Slot corruptSlot =
        new Slot(
            "s-corrupt",
            "redis-pinned",
            "redis-pinned-db-not-a-number",
            new RedisPinnedConnection("redis", "127.0.0.1", 1, null),
            null,
            new SlotCredentials("slot-s-corrupt", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            false,
            instance);

    ReconcileResult first =
        newDriver(admin, jedis)
            .reconcile(instanceHandle, List.of(slot("s-live", "3"), corruptSlot));
    assertThat(first.deletedRouteSlotIds()).isEmpty();
    verify(jedis, never()).flushDB();
    assertThat(admin.hasRoute("s-orphan-db")).as("第一轮损坏护栏触发 → 孤儿路由依据保留（下轮仍可发现）").isTrue();

    ReconcileResult second =
        newDriver(admin, jedis).reconcile(instanceHandle, List.of(slot("s-live", "3")));

    assertThat(second.deletedRouteSlotIds()).containsExactly("s-orphan-db");
    assertThat(admin.hasRoute("s-orphan-db")).isFalse();
    verify(jedis).select(7);
    verify(jedis).flushDB();
  }

  @Test
  void reconcile_flushFailsRound1_routeKeptAsAnchor_dataClearedNextRound() {
    StatefulCamelliaAdminFake admin = new StatefulCamelliaAdminFake();
    admin.seed(new RouteSummary("s-live", 3, true));
    admin.seed(new RouteSummary("s-orphan-db", 7, true));
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash-db-mover"))
        .thenReturn(List.of("default", "kailash-db-mover"));
    doThrow(new JedisConnectionException("backend busy")).when(jedis).flushDB();

    assertThatThrownBy(
            () -> newDriver(admin, jedis).reconcile(instanceHandle, List.of(slot("s-live", "3"))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("reconcile cleanup failed midway");
    assertThat(admin.hasRoute("s-orphan-db")).as("第一轮数据清理失败 → 孤儿路由依据保留（下轮仍可发现）").isTrue();

    Jedis recovered = mock(Jedis.class);
    when(recovered.aclUsers())
        .thenReturn(List.of("default", "kailash-db-mover"))
        .thenReturn(List.of("default", "kailash-db-mover"));
    doAnswer(
            inv -> {
              admin.trace().add("flushDB:7");
              return "OK";
            })
        .when(recovered)
        .flushDB();
    ReconcileResult second =
        newDriver(admin, recovered).reconcile(instanceHandle, List.of(slot("s-live", "3")));

    assertThat(second.deletedRouteSlotIds()).containsExactly("s-orphan-db");
    assertThat(admin.hasRoute("s-orphan-db")).isFalse();
    verify(recovered).select(7);

    assertThat(admin.trace()).containsExactly("flushDB:7", "deleteRoute:s-orphan-db");
  }

  @Test
  void reconcile_slotAppearsMidRound_newSlotUntouched() {
    when(adminClient.getRoutes())
        .thenReturn(List.of(new RouteSummary("s-live", 3, true)))
        .thenReturn(
            List.of(
                new RouteSummary("s-live", 3, true),
                new RouteSummary("s-new", 5, true)));
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash-db-mover", "slot-s-live", "slot-s-new"))
        .thenReturn(List.of("default", "kailash-db-mover", "slot-s-live", "slot-s-new"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-live", "3")));

    verify(adminClient, never()).deleteRoute(anyString());
    verify(jedis, never()).aclDelUser(anyString());

    verify(jedis, never()).select(5);
    verify(jedis, never()).flushDB();
    assertThat(result.deletedRouteSlotIds()).isEmpty();
    assertThat(result.deletedAclUsernames()).isEmpty();
    assertThat(result.missingResourceSlotIds()).isEmpty();
  }

  @Test
  void reconcile_aclUserAppearsMidRound_newSlotRouteUntouched() {
    when(adminClient.getRoutes())
        .thenReturn(
            List.of(new RouteSummary("s-live", 3, true), new RouteSummary("s-new", 5, true)))
        .thenReturn(
            List.of(new RouteSummary("s-live", 3, true), new RouteSummary("s-new", 5, true)));
    when(jedis.aclUsers())
        .thenReturn(List.of("default", "kailash-db-mover", "slot-s-live"))
        .thenReturn(List.of("default", "kailash-db-mover", "slot-s-live", "slot-s-new"));

    ReconcileResult result = driver.reconcile(instanceHandle, List.of(slot("s-live", "3")));

    verify(adminClient, never()).deleteRoute("s-new");
    verify(jedis, never()).aclDelUser("slot-s-new");
    verify(jedis, never()).select(5);
    verify(jedis, never()).flushDB();
    assertThat(result.deletedRouteSlotIds()).isEmpty();
    assertThat(result.deletedAclUsernames()).isEmpty();
  }

  @Test
  void acquire_slotWithoutInstance_throwsInternalError() {
    assertThatThrownBy(
            () -> driver.acquire(new ShellRequest("s-legacy", "3", null, emptyShellSpec(), null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
    verify(jedis, never()).select(anyInt());
  }

  @Test
  void snapshot_nullResourceName_failsFast() {
    Slot orphan =
        new Slot(
            "s-null-rn",
            "redis-pinned",
            null,
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            false,
            instance);
    assertThatThrownBy(() -> driver.snapshot(shellFrom(orphan)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("resourceName null");
  }

  @Test
  void acquire_closesConnectionAfterVerb() {
    driver.acquire(shell("s-close", "3"));
    verify(jedis).close();
  }

  private static ShellSpec emptyShellSpec() {
    return new ShellSpec(null, null, null, null, null, null);
  }

  private ShellRequest shell(String slotId, String resourceName) {
    return new ShellRequest(slotId, resourceName, null, emptyShellSpec(), instanceHandle);
  }

  private ShellRequest shellFrom(Slot slot) {
    return new ShellRequest(
        slot.slotId(), slot.resourceName(), null, emptyShellSpec(), instanceHandle);
  }

  private SeedRequest seedReq(String slotId, String resourceName) {
    return new SeedRequest(
        slotId,
        resourceName,
        new SlotCredentials("slot-" + slotId, "pw", null),
        new RedisPinnedConnection("redis", "127.0.0.1", 1, Integer.parseInt(resourceName)),
        instanceHandle);
  }

  private Slot slot(String slotId, String resourceName) {
    return new Slot(
        slotId,
        "redis-pinned",
        resourceName,
        new RedisPinnedConnection(
            "redis", "127.0.0.1", 1, resourceName == null ? null : Integer.parseInt(resourceName)),
        null,
        new SlotCredentials("slot-" + slotId, "pw", null),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        false,
        instance);
  }

  private RedisPinnedSlotDriver newDriver(CamelliaAdminClient admin, Jedis jedisConn) {
    return new RedisPinnedSlotDriver(
        catalog, snapshotStore, new RedisPinnedPluginProperties(), h -> jedisConn, h -> admin);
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

  @Test
  void probeHealth_delFailsAfterSuccessfulSet_staysUp() throws Exception {
    try (MiniRespStub stub = MiniRespStub.start("DEL")) {

      when(catalog.require("redis-pinned", INSTANCE_NAME))
          .thenReturn(handleWith("redis://127.0.0.1:" + stub.port(), fullAttributes()));
      Slot probe =
          new Slot(
              "s-del-fail",
              "redis-pinned",
              "3",
              new RedisPinnedConnection("redis", "127.0.0.1", stub.port(), 3),
              null,
              new SlotCredentials("slot-s-del-fail", "pw", null),
              SlotStatus.PROVISIONED,
              null,
              null,
              null,
              false,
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

  private void stubScanOnePage(String... keys) {
    when(jedis.scan(eq(ScanParams.SCAN_POINTER_START), any(ScanParams.class)))
        .thenReturn(new ScanResult<>("0", List.of(keys)));
  }
}
