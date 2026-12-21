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
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import org.apache.hc.core5.util.Timeout;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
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
    return new Slot(
        slotId,
        "elasticsearch",
        resourceName,
        ClientTestConnection.of("http", "es", 9200),
        Map.of("http", "http://es:9200"),
        userPassCredentials(),
        SlotStatus.PROVISIONED,
        null,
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
  void acquire_failsIfConnectionMissing() {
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
  void acquire_failsIfSnapshotIdMissing() {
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
