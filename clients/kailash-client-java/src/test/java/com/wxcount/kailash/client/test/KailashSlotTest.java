/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.HttpExchange;
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.client.api.SnapshotControllerApi;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.hc.core5.util.Timeout;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KailashSlotTest {

  private static final Instant FIXED_INSTANT = Instant.parse("2026-08-08T00:00:00Z");

  private static SlotSpec esSpec() {
    return ClientTestSlotSpec.of(KailashSlot.CATEGORY_ELASTICSEARCH);
  }

  private static SlotSpec pgSpec() {
    return ClientTestSlotSpec.of(KailashSlot.CATEGORY_POSTGRESQL);
  }

  private static SlotSpec hatchetSpec() {
    return ClientTestSlotSpec.of(KailashSlot.CATEGORY_HATCHET);
  }

  private static SlotSpec redisSpec() {
    return ClientTestSlotSpec.of("redis");
  }

  private static SlotCredentials userPassCredentials() {
    return new SlotCredentials("elastic", "pw", null);
  }

  private static SlotCredentials tokenCredentials() {
    return new SlotCredentials(null, null, "jwt-token");
  }

  private static Slot esSlot(String slotId, String resourceName) {
    return esSlot(slotId, resourceName, null);
  }

  private static Slot esSlot(String slotId, String resourceName, Instant expiresAt) {
    return new Slot(
        slotId,
        "elasticsearch",
        resourceName,
        ClientTestConnection.of("http", "es", 9200),
        Map.of("http", "http://es:9200"),
        userPassCredentials(),
        SlotStatus.PROVISIONED,
        expiresAt,
        null,
        null,
        Boolean.TRUE,
        null);
  }

  private static KailashSlot freshKailashSlot(
      SlotControllerApi slotApi,
      SnapshotControllerApi snapshotApi,
      ApiClient apiClient,
      SlotSpec spec,
      Slot slotStub,
      Snapshot snapshotStub) {
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);
    when(slotApi.snapshot(eq(slotStub.slotId()), any())).thenReturn(snapshotStub);
    return KailashSlot.forTesting(apiClient, slotApi, snapshotApi, spec);
  }

  @Test
  void acquire_callsAcquireApiWithCategoryFromSpec() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub = esSlot("slot-1", "tenant_demo_kb");
    SlotSpec spec = esSpec();
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            spec,
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.resourceName()).isEqualTo("tenant_demo_kb");

    ArgumentCaptor<AcquireRequest> captor = ArgumentCaptor.forClass(AcquireRequest.class);
    verify(slotApi).acquire(captor.capture());
    assertThat(captor.getValue().spec().category()).isEqualTo(spec.category());
  }

  @Test
  void acquire_returnsSlotWithResourceName_connectionAndUrlsPassThrough() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub = esSlot("slot-1", "tenant_demo_resource");
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.resourceName()).isEqualTo("tenant_demo_resource");

    assertThat(kailashSlot.connection()).isSameAs(slotStub.connection());
    assertThat(kailashSlot.connection().scheme()).isEqualTo("http");
    assertThat(kailashSlot.connection().host()).isEqualTo("es");
    assertThat(kailashSlot.connection().port()).isEqualTo(9200);
    assertThat(kailashSlot.urls()).containsExactlyEntriesOf(Map.of("http", "http://es:9200"));
  }

  @Test
  void acquire_connectionMissing_releasesSlotBeforeThrowing() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            null,
            null,
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);

    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    assertThatThrownBy(() -> KailashSlot.forTesting(apiClient, slotApi, snapshotApi, esSpec()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("connection");
    verify(slotApi).release("slot-1");
  }

  @Test
  void acquireWithoutSnapshot_connectionMissing_releasesSlotBeforeThrowing() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            null,
            null,
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    assertThatThrownBy(
            () -> KailashSlot.forTestingWithoutSnapshot(apiClient, slotApi, snapshotApi, esSpec()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("connection");
    verify(slotApi).release("slot-1");
  }

  @Test
  void acquireWithoutSnapshot_connectionMissingAndSlotIdMissing_skipsRollbackRelease() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    Slot slotStub =
        new Slot(
            null,
            "elasticsearch",
            "tenant_demo_kb",
            null,
            null,
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    assertThatThrownBy(
            () -> KailashSlot.forTestingWithoutSnapshot(apiClient, slotApi, snapshotApi, esSpec()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("connection");

    verify(slotApi, never()).release(any());

  }

  @Test
  void acquire_snapshotsAfterAcquire() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub = esSlot("slot-1", "tenant_demo_kb");
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.snapshot().snapshotId()).isEqualTo("snap-1");
    verify(slotApi).snapshot(eq("slot-1"), any());
  }

  @Test
  void acquire_snapshotIdMissing_releasesSlotBeforeThrowing() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub = esSlot("slot-1", "tenant_demo_kb");
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);
    when(slotApi.snapshot(eq("slot-1"), any()))
        .thenReturn(new Snapshot(null, "slot-1", FIXED_INSTANT, true, null, null, null, null));

    assertThatThrownBy(() -> KailashSlot.forTesting(apiClient, slotApi, snapshotApi, esSpec()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("snapshotId");
    verify(slotApi).release("slot-1");
  }

  @Test
  void restore_callsSnapshotApiRestore() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub = esSlot("slot-1", "tenant_demo_kb");
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));
    doNothing().when(snapshotApi).restore("snap-1");

    kailashSlot.restore();

    verify(snapshotApi).restore("snap-1");
  }

  @Test
  void close_callsReleaseSlotId() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub = esSlot("slot-1", "tenant_demo_kb");
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    kailashSlot.close();

    verify(slotApi).release("slot-1");
  }

  @Test
  void close_releaseAndClientCloseFailure_preservesReleaseAndSuppressesCloseFailure()
      throws IOException {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            esSlot("slot-1", "tenant_demo_kb"),
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));
    RuntimeException releaseFailure = new IllegalStateException("release failed");
    IOException closeFailure = new IOException("client close failed");
    doThrow(releaseFailure).when(slotApi).release("slot-1");
    doThrow(closeFailure).when(apiClient).close();

    assertThatThrownBy(kailashSlot::close)
        .isSameAs(releaseFailure)
        .satisfies(error -> assertThat(error.getSuppressed()).containsExactly(closeFailure));
    verify(apiClient).close();
  }

  @Test
  void acquire_rollbackReleaseFailure_isAddedAsSuppressed() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            null,
            null,
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    RuntimeException releaseFailure = new IllegalStateException("rollback release failed");
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);
    doThrow(releaseFailure).when(slotApi).release("slot-1");

    assertThatThrownBy(() -> KailashSlot.forTesting(apiClient, slotApi, snapshotApi, esSpec()))
        .isInstanceOfSatisfying(
            AssertionError.class,
            error -> assertThat(error.getSuppressed()).containsExactly(releaseFailure));
  }

  @Test
  void release_successThenSecondCallFailsWithAlreadyReleased() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            esSlot("slot-1", "tenant_demo_kb"),
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    kailashSlot.release();

    assertThatThrownBy(kailashSlot::release)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("already released");
    verify(slotApi, times(1)).release("slot-1");
  }

  @Test
  void release_apiFailure_resetsToActiveSoRetrySucceeds() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            esSlot("slot-1", "tenant_demo_kb"),
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));
    RuntimeException releaseFailure = new IllegalStateException("release failed");
    doThrow(releaseFailure).doNothing().when(slotApi).release("slot-1");

    assertThatThrownBy(kailashSlot::release).isSameAs(releaseFailure);
    kailashSlot.release();

    verify(slotApi, times(2)).release("slot-1");
  }

  @Test
  void release_secondCallWhileFirstInFlight_failsWithReleasing() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            esSlot("slot-1", "tenant_demo_kb"),
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));
    CountDownLatch releaseEntered = new CountDownLatch(1);
    CountDownLatch allowRelease = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              releaseEntered.countDown();
              assertThat(allowRelease.await(5, TimeUnit.SECONDS)).isTrue();
              return null;
            })
        .when(slotApi)
        .release("slot-1");
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<?> firstRelease = executor.submit(kailashSlot::release);
      assertThat(releaseEntered.await(5, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(kailashSlot::release)
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("being released");

      allowRelease.countDown();
      firstRelease.get(5, TimeUnit.SECONDS);
      verify(slotApi, times(1)).release("slot-1");
    } finally {
      allowRelease.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void release_waitingCallKeepsBeingReleasedWhenFirstReleaseFails() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            esSlot("slot-1", "tenant_demo_kb"),
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));
    RuntimeException releaseFailure = new IllegalStateException("first release failed");
    CountDownLatch releaseEntered = new CountDownLatch(1);
    CountDownLatch allowFailure = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              releaseEntered.countDown();
              assertThat(allowFailure.await(5, TimeUnit.SECONDS)).isTrue();
              throw releaseFailure;
            })
        .when(slotApi)
        .release("slot-1");
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<?> firstRelease = executor.submit(kailashSlot::release);
      assertThat(releaseEntered.await(5, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(kailashSlot::release)
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("being released");

      allowFailure.countDown();
      assertThatThrownBy(() -> firstRelease.get(5, TimeUnit.SECONDS)).hasCause(releaseFailure);
      verify(slotApi, times(1)).release("slot-1");
    } finally {
      allowFailure.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void acquire_withClient_doesNotCloseCallerClientOnClose() throws Exception {
    KailashClient client = mock(KailashClient.class);
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(client.apiClient()).thenReturn(apiClient);
    when(apiClient.exchange()).thenReturn(exchange);
    when(exchange.post(eq("/api/slots"), any(AcquireRequest.class), eq(Slot.class)))
        .thenReturn(esSlot("slot-1", "tenant_demo_kb"));
    when(exchange.post(
            eq("/api/slots/slot-1/snapshot"), any(SnapshotCreateRequest.class), eq(Snapshot.class)))
        .thenReturn(new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    KailashSlot kailashSlot = KailashSlot.acquire(client, esSpec());

    verify(exchange)
        .post(
            eq("/api/slots/slot-1/snapshot"), any(SnapshotCreateRequest.class), eq(Snapshot.class));
    kailashSlot.close();
    verify(apiClient, never()).close();
    verify(client, never()).close();
  }

  @Test
  void acquire_withBaseUrl_closesOwnClientOnClose() throws Exception {
    KailashClient.Builder builder = mock(KailashClient.Builder.class);
    KailashClient client = mock(KailashClient.class);
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(builder.timeout(Timeout.ofSeconds(30))).thenReturn(builder);
    when(builder.build()).thenReturn(client);
    when(client.apiClient()).thenReturn(apiClient);
    when(apiClient.exchange()).thenReturn(exchange);
    when(exchange.post(eq("/api/slots"), any(AcquireRequest.class), eq(Slot.class)))
        .thenReturn(esSlot("slot-1", "tenant_demo_kb"));
    when(exchange.post(
            eq("/api/slots/slot-1/snapshot"), any(SnapshotCreateRequest.class), eq(Snapshot.class)))
        .thenReturn(new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    try (MockedStatic<KailashClient> kailash = mockStatic(KailashClient.class)) {
      kailash
          .when(() -> KailashClient.builder(any(String.class), any(Credentials.class)))
          .thenReturn(builder);
      KailashSlot kailashSlot =
          KailashSlot.acquire(
              "http://127.0.0.1:1", esSpec(), Credentials.password("root", "it-root-pwd"));

      kailashSlot.close();
    }

    verify(apiClient).close();
  }

  @Test
  void slotId_and_expiresAt_returnDtoValues() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            esSlot("slot-1", "tenant_demo_kb", FIXED_INSTANT),
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.slotId()).isEqualTo("slot-1");
    assertThat(kailashSlot.expiresAt()).isEqualTo(FIXED_INSTANT);
  }

  @Test
  void toString_masksQueryWhenAuthUrlHasNoPath() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);
    Slot slotStub =
        new Slot(
            "slot-1",
            KailashSlot.CATEGORY_POSTGRESQL,
            "tenant_demo_kb",
            ClientTestConnection.of("postgresql", "pg", 5432),
            Map.of("jdbcAuth", "jdbc:postgresql://role:SECRET@pg:5432?user=a&password=b"),
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            FIXED_INSTANT,
            null,
            null,
            Boolean.TRUE,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            pgSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.toString())
        .contains("jdbc:postgresql://***@pg:5432?user=***&password=***")
        .doesNotContain("SECRET", "user=a", "password=b");
  }

  @Test
  void pgSlot_usesPgCategory_acquiresAndCloses() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-pg-1",
            KailashSlot.CATEGORY_POSTGRESQL,
            "tenant_demo_kb",
            ClientTestConnection.of("postgresql", "pg", 5432),
            Map.of("jdbc", "jdbc:postgresql://pg:5432/tenant_demo_kb"),
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            pgSpec(),
            slotStub,
            new Snapshot("snap-pg-1", "slot-pg-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.resourceName()).isEqualTo("tenant_demo_kb");
    assertThat(kailashSlot.urls().get("jdbc"))
        .isEqualTo("jdbc:postgresql://pg:5432/tenant_demo_kb");
    kailashSlot.close();

    ArgumentCaptor<AcquireRequest> acquired = ArgumentCaptor.forClass(AcquireRequest.class);
    verify(slotApi).acquire(acquired.capture());

    assertThat(acquired.getValue().spec().category()).isEqualTo(KailashSlot.CATEGORY_POSTGRESQL);
    verify(slotApi).release("slot-pg-1");
  }

  @Test
  void categoryHatchet_constantIsHatchet() {

    assertThat(KailashSlot.CATEGORY_HATCHET).isEqualTo("hatchet");
    assertThat(hatchetSpec().category()).isEqualTo(KailashSlot.CATEGORY_HATCHET);
  }

  @Test
  void credentials_returnsAcquireResponseCredentials() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            ClientTestConnection.of(null, "hatchet", 7077),
            Map.of("grpc", "hatchet:7077"),
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            hatchetSpec(),
            slotStub,
            new Snapshot(
                "snap-h-1", "slot-hatchet-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.credentials()).isEqualTo(tokenCredentials());
    assertThat(kailashSlot.credentials().token()).isEqualTo("jwt-token");
  }

  @Test
  void credentials_returnsNullForNoAuthSlot() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-redis-1",
            "redis",
            "0",
            ClientTestConnection.of("redis", "redis", 6379),
            Map.of("redis", "redis://redis:6379"),
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            redisSpec(),
            slotStub,
            new Snapshot(
                "snap-redis-1", "slot-redis-1", FIXED_INSTANT, true, null, null, null, null));

    assertThat(kailashSlot.credentials()).isNull();
  }

  @Test
  void acquireWithoutSnapshot_doesNotCallSnapshot_accessorsWork() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            ClientTestConnection.of(null, "172.17.0.1", 47434),
            Map.of("grpc", "172.17.0.1:47434"),
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    KailashSlot kailashSlot =
        KailashSlot.forTestingWithoutSnapshot(apiClient, slotApi, snapshotApi, hatchetSpec());

    verify(slotApi, org.mockito.Mockito.never()).snapshot( any(), any());

    assertThat(kailashSlot.connection().host()).isEqualTo("172.17.0.1");
    assertThat(kailashSlot.connection().port()).isEqualTo(47434);
    assertThat(kailashSlot.urls()).containsExactlyEntriesOf(Map.of("grpc", "172.17.0.1:47434"));
    assertThat(kailashSlot.resourceName()).isEqualTo("tenant-uuid-1");

    kailashSlot.close();
    verify(slotApi).release("slot-hatchet-1");
  }

  @Test
  void acquire_buildsBusinessClientWithThirtySecondTimeout() {
    KailashClient.Builder builder = mock(KailashClient.Builder.class);
    when(builder.timeout(Timeout.ofSeconds(30))).thenReturn(builder);
    when(builder.build()).thenThrow(new IllegalStateException("stop-after-timeout"));

    try (MockedStatic<KailashClient> kailash = mockStatic(KailashClient.class)) {
      kailash
          .when(() -> KailashClient.builder(any(String.class), any(Credentials.class)))
          .thenReturn(builder);

      assertThatThrownBy(
              () ->
                  KailashSlot.acquire(
                      "http://127.0.0.1:1", esSpec(), Credentials.password("root", "it-root-pwd")))
          .hasMessage("stop-after-timeout");
      verify(builder).timeout(Timeout.ofSeconds(30));
    }
  }

  @Test
  void acquire_runtimeFailureClosesClientAndPreservesOriginalException() throws IOException {
    assertAcquireFailureClosesClient(
        new IllegalStateException("acquire failed"), new IOException("close failed"));
  }

  @Test
  void acquire_errorClosesClientAndPreservesOriginalException() throws IOException {
    assertAcquireFailureClosesClient(
        new AssertionError("acquire failed"), new IOException("close failed"));
  }

  @Test
  void acquire_runtimeFailureWithSuccessfulClosePreservesOriginalException() throws IOException {
    assertAcquireFailureClosesClient(new IllegalStateException("acquire failed"), null);
  }

  private static void assertAcquireFailureClosesClient(Throwable failure, IOException closeFailure)
      throws IOException {
    KailashClient.Builder builder = mock(KailashClient.Builder.class);
    KailashClient client = mock(KailashClient.class);
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(builder.timeout(Timeout.ofSeconds(30))).thenReturn(builder);
    when(builder.build()).thenReturn(client);
    when(client.apiClient()).thenReturn(apiClient);
    when(apiClient.exchange()).thenReturn(exchange);
    when(exchange.post(eq("/api/slots"), any(AcquireRequest.class), eq(Slot.class)))
        .thenThrow(failure);
    if (closeFailure != null) {
      doThrow(closeFailure).when(client).close();
    }

    try (MockedStatic<KailashClient> kailash = mockStatic(KailashClient.class)) {
      kailash
          .when(() -> KailashClient.builder(any(String.class), any(Credentials.class)))
          .thenReturn(builder);

      assertThatThrownBy(
              () ->
                  KailashSlot.acquire(
                      "http://127.0.0.1:1", esSpec(), Credentials.password("root", "it-root-pwd")))
          .isSameAs(failure);
    }
    verify(client).close();
    if (closeFailure == null) {
      assertThat(failure.getSuppressed()).isEmpty();
    } else {
      assertThat(failure.getSuppressed()).containsExactly(closeFailure);
    }
  }

  @Test
  void acquireWithoutSnapshot_successDoesNotCloseClientBeforeFixtureClose() throws Exception {
    KailashClient.Builder builder = mock(KailashClient.Builder.class);
    KailashClient client = mock(KailashClient.class);
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(builder.timeout(Timeout.ofSeconds(30))).thenReturn(builder);
    when(builder.build()).thenReturn(client);
    when(client.apiClient()).thenReturn(apiClient);
    when(apiClient.exchange()).thenReturn(exchange);
    when(exchange.post(eq("/api/slots"), any(AcquireRequest.class), eq(Slot.class)))
        .thenReturn(esSlot("slot-1", "tenant_demo_kb"));

    try (MockedStatic<KailashClient> kailash = mockStatic(KailashClient.class)) {
      kailash
          .when(() -> KailashClient.builder(any(String.class), any(Credentials.class)))
          .thenReturn(builder);
      KailashSlot slot =
          KailashSlot.acquireWithoutSnapshot(
              "http://127.0.0.1:1", esSpec(), Credentials.password("root", "it-root-pwd"));
      verify(client, never()).close();
      verify(apiClient, never()).close();
      slot.close();
    }
    verify(apiClient).close();
    verify(client, never()).close();
  }

  @Test
  void restore_withoutSnapshot_failsFast() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            ClientTestConnection.of(null, "172.17.0.1", 47434),
            Map.of("grpc", "172.17.0.1:47434"),
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    KailashSlot kailashSlot =
        KailashSlot.forTestingWithoutSnapshot(apiClient, slotApi, snapshotApi, hatchetSpec());

    assertThatThrownBy(kailashSlot::restore)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("acquireWithoutSnapshot");
  }
}
