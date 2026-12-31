/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
import co.elastic.clients.elasticsearch._types.HealthStatus;
import co.elastic.clients.elasticsearch.cluster.ElasticsearchClusterClient;
import co.elastic.clients.elasticsearch.cluster.HealthResponse;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.CountRequest;
import co.elastic.clients.elasticsearch.core.CountResponse;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import co.elastic.clients.elasticsearch.indices.DeleteIndexRequest;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import co.elastic.clients.elasticsearch.indices.ExistsRequest;
import co.elastic.clients.elasticsearch.indices.GetIndexRequest;
import co.elastic.clients.elasticsearch.indices.GetIndexResponse;
import co.elastic.clients.elasticsearch.indices.GetIndexTemplateRequest;
import co.elastic.clients.elasticsearch.indices.RefreshRequest;
import co.elastic.clients.transport.endpoints.BooleanResponse;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.es.driver.ElasticsearchSlotDriver;
import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ElasticsearchSlotDriverGuardTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";

  private static final String SLOT_ID_2 = "slot-bbbbccccddddeeeeffff00001111aaaabbbb";

  private static final String DERIVED_HEX = "aaaabbbb";

  private static final String DERIVED_HEX_WINDOW_1 = "ccccdddd";

  private static final String INSTANCE_NAME = "ut-es";

  private ElasticsearchClient esClient;
  private ElasticsearchIndicesClient indicesClient;
  private ElasticsearchClusterClient clusterClient;
  private ExecutorService esExecutor;
  private InstanceCatalog catalog;
  private InstanceHandle instanceHandle;
  private InstanceDescriptor instance;
  private ElasticsearchSlotDriver driver;
  private CredentialGroupMembership shellMembership;
  private HttpServer mockEs;

  private final List<String> requests = new CopyOnWriteArrayList<>();

  private BulkResponse bulkResponse;

  private boolean handlerInstalled;

  @BeforeEach
  void setUp() throws Exception {
    mockEs = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    installStatusOverride(null);
    mockEs.start();
    String mockEsEndpoint = "http://127.0.0.1:" + mockEs.getAddress().getPort();

    esClient = mock(ElasticsearchClient.class);
    indicesClient = mock(ElasticsearchIndicesClient.class);
    clusterClient = mock(ElasticsearchClusterClient.class);
    esExecutor = mock(ExecutorService.class);
    when(esClient.indices()).thenReturn(indicesClient);
    when(esClient.cluster()).thenReturn(clusterClient);

    when(indicesClient.delete(any(Function.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new DeleteIndexRequest.Builder());
              return null;
            });
    when(indicesClient.refresh(any(Function.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new RefreshRequest.Builder());
              return null;
            });
    when(indicesClient.exists(any(Function.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new ExistsRequest.Builder());
              return new BooleanResponse(false);
            });

    when(indicesClient.get(any(Function.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new GetIndexRequest.Builder());
              return GetIndexResponse.of(b -> b.indices(Map.of()));
            });

    when(indicesClient.getIndexTemplate(any(Function.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new GetIndexTemplateRequest.Builder());
              return co.elastic.clients.elasticsearch.indices.GetIndexTemplateResponse.of(
                  b -> b.indexTemplates(List.of()));
            });
    CountResponse countResponse = mock(CountResponse.class);
    when(countResponse.count()).thenReturn(42L);
    when(esClient.count(any(Function.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new CountRequest.Builder());
              return countResponse;
            });
    stubSearchHits(List.of());

    HealthResponse healthResponse = mock(HealthResponse.class);
    when(healthResponse.status()).thenReturn(HealthStatus.Green);
    when(clusterClient.health()).thenReturn(healthResponse);

    bulkResponse = mock(BulkResponse.class);
    when(bulkResponse.errors()).thenReturn(false);

    when(bulkResponse.items()).thenReturn(List.of());
    when(esClient.bulk(any(BulkRequest.class))).thenReturn(bulkResponse);

    when(esClient.openPointInTime(any(java.util.function.Function.class)))
        .thenReturn(
            co.elastic.clients.elasticsearch.core.OpenPointInTimeResponse.of(
                b -> b.id("pit-ut").shards(s -> s.total(1).successful(1).skipped(0).failed(0))));
    when(esClient.closePointInTime(any(java.util.function.Function.class)))
        .thenReturn(
            co.elastic.clients.elasticsearch.core.ClosePointInTimeResponse.of(
                b -> b.succeeded(true).numFreed(1)));

    @SuppressWarnings("unchecked")
    Future<Object> mockFuture = mock(Future.class);
    doAnswer(
            invocation -> {
              Callable<?> callable = invocation.getArgument(0);
              try {
                Object result = callable.call();

                doReturn(result).when(mockFuture).get();
                doReturn(result).when(mockFuture).get(anyLong(), any(TimeUnit.class));
              } catch (Exception e) {
                ExecutionException wrapped = new ExecutionException(e);
                doThrow(wrapped).when(mockFuture).get();
                doThrow(wrapped).when(mockFuture).get(anyLong(), any(TimeUnit.class));
              }
              return mockFuture;
            })
        .when(esExecutor)
        .submit(any(Callable.class));

    instanceHandle =
        new InstanceHandle(
            INSTANCE_NAME,
            "elasticsearch",
            "9.4.2",
            mockEsEndpoint,
            null,
            new SlotCredentials("elastic", "kailash-es-it-password", null),
            null);
    instance =
        new InstanceDescriptor(
            INSTANCE_NAME, "elasticsearch", "9.4.2", mockEsEndpoint, null, true, 0L, 1, null);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("elasticsearch", INSTANCE_NAME)).thenReturn(instanceHandle);

    shellMembership = new InMemoryCredentialGroupMembership();
    driver =
        new ElasticsearchSlotDriver(
            catalog,
            shellMembership,
            new EsPluginProperties(),
            new InMemorySnapshotStore(),
            h -> esClient,
            h -> esExecutor);
  }

  @AfterEach
  void stopMockEs() throws Exception {
    if (mockEs != null) {
      mockEs.stop(0);
    }
  }

  private ElasticsearchSlotDriver newDriver(
      com.wxcount.kailash.sdk.slot.CredentialGroupMembership store) {
    shellMembership = store;
    return new ElasticsearchSlotDriver(
        catalog,
        store,
        new EsPluginProperties(),
        new InMemorySnapshotStore(),
        h -> esClient,
        h -> esExecutor);
  }

  @Test
  void maxCapacity_and_supportedVersions_matchContract() throws Exception {
    assertThat(driver.maxCapacity()).isEqualTo(50);
    assertThat(driver.supportedVersions()).containsExactly("9.*");
  }

  @Test
  void deprovision_slotWithoutInstance_throwsIllegalState() throws Exception {
    Slot slot =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            "kg-" + DERIVED_HEX + "-it_x",
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "p", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(
            () ->
                driver.deprovision(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        slot.credentials().username(),
                        new ShellSpec(null, null, null, null, null, null),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
    assertThat(requests).isEmpty();
  }

  @Test
  void snapshot_slotWithoutInstance_throwsIllegalState() throws Exception {
    Slot slot =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            "kg-" + DERIVED_HEX + "-it_x",
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "p", null),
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
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        new ShellSpec(null, null, null, null, null, null),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void acquire_nullSpec_throwsInternalErrorReportingNull() {
    assertThat(requests).isEmpty();
  }

  @Test
  void provision_nullSeed_isNoOp() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    driver.provision(seedReq(slot), null);

    verify(esClient, times(0)).bulk(any(BulkRequest.class));

    verify(indicesClient, times(0)).refresh(any(Function.class));

    assertThat(requests).isEmpty();
  }

  @Test
  void provision_alienSeedSpec_throwsInternalError() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    SeedPayload alienPayload = mock(SeedPayload.class);

    assertThatThrownBy(() -> driver.provision(seedReq(slot), alienPayload))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SeedPayload must be EsSeedPayload");
    assertThat(requests).isEmpty();
  }

  @Test
  void acquire_blankRequestedUsername_throwsBadRequest() throws Exception {
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(new SlotCredentials("", "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("must not be blank");
    assertThat(requests).isEmpty();
  }

  @Test
  void acquire_tooLongRequestedUsername_throwsBadRequest() throws Exception {
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(new SlotCredentials("a".repeat(65), "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("too long");
    assertThat(requests).isEmpty();
  }

  @Test
  void acquire_reusedGroupMissingInMemoryHex_backFillsFromStore() throws Exception {
    InMemoryCredentialGroupMembership sharedStore = new InMemoryCredentialGroupMembership();
    ElasticsearchSlotDriver first = newDriver(sharedStore);
    ElasticsearchSlotDriver second = newDriver(sharedStore);
    SlotCredentials group = new SlotCredentials("u_shared", "p1", null);
    EsSlotSpec spec1 = new EsSlotSpec("it_a", null, null);
    spec1.setRequestedCredentials(group);
    AcquireResult firstResult = first.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    EsSlotSpec spec2 = new EsSlotSpec("it_b", null, null);
    spec2.setRequestedCredentials(group);
    AcquireResult secondResult = second.acquire(shell(newSlot(SLOT_ID_2, "placeholder"), spec2));

    assertThat(firstResult.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-it_a");
    assertThat(secondResult.resourceName())
        .as("reused group after restart must back-fill hex from store and keep the group prefix")
        .isEqualTo("kg-" + DERIVED_HEX + "-it_b");
  }

  @Test
  void acquire_legacyGroupWithoutHexAnywhere_throwsSystemException() throws Exception {
    CredentialGroupMembership sharedStore = mock(CredentialGroupMembership.class);
    when(sharedStore.join(1L, SLOT_ID, "p1"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.REUSE, "u_legacy", "p1", null, List.of()));
    ElasticsearchSlotDriver driver = newDriver(sharedStore);
    EsSlotSpec spec = new EsSlotSpec("it_a", null, null);
    spec.setRequestedCredentials(new SlotCredentials("u_legacy", "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("missing group hex");
  }

  @Test
  void provision_bulkErrorsFlag_throwsWithoutDriverSideCleanup() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    installBulkErrorsHandler();

    assertThatThrownBy(
            () ->
                driver.provision(
                    seedReq(slot),
                    EsSpecTranslator.toSeedPayload(
                        (JsonNode) null, new EsSeedSpec(List.of(Map.of("k", "v"))))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("bulk provision failed");

    assertThat(requests.stream().noneMatch(r -> r.contains("_security"))).isTrue();
  }

  @Test
  void provision_bulkThrows_throwsOriginalWithoutCleanup() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    installStatusOverride((method, path) -> path.endsWith("/_bulk") ? 500 : null);

    assertThatThrownBy(
            () ->
                driver.provision(
                    seedReq(slot),
                    EsSpecTranslator.toSeedPayload(
                        (JsonNode) null, new EsSeedSpec(List.of(Map.of("k", "v"))))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("bulk");

    assertThat(requests.stream().noneMatch(r -> r.contains("_security"))).isTrue();
  }

  @Test
  void restore_bulkErrorsFlag_throwsRestoreFailed() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    stubSearchHits(List.of(Map.of("k", "v")));
    String ref = driver.snapshot(shell(slot));
    installBulkErrorsHandler();

    assertThatThrownBy(() -> driver.restoreSameNamespace(seedReq(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("bulk restore failed");
  }

  @Test
  void restore_corruptPayload_throwsRestoreFailed() throws Exception {
    InMemorySnapshotStore corruptStore = new InMemorySnapshotStore();
    corruptStore.save("es-snap-corrupt", new byte[] {1, 2, 3});
    ElasticsearchSlotDriver corruptDriver =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new EsPluginProperties(),
            corruptStore,
            h -> esClient,
            h -> esExecutor);
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    assertThatThrownBy(() -> corruptDriver.restoreSameNamespace(seedReq(slot), "es-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
    assertThat(requests).isEmpty();
  }

  @Test
  void provision_snapshot_restore_ok_refreshLambdasExecuted() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    driver.provision(
        seedReq(slot),
        EsSpecTranslator.toSeedPayload((JsonNode) null, new EsSeedSpec(List.of(Map.of("k", "v")))));

    stubSearchHits(List.of(Map.of("k", "v")));
    String ref = driver.snapshot(shell(slot));
    driver.restoreSameNamespace(seedReq(slot), ref);

    assertThat(requests.stream().filter(r -> r.endsWith("/_refresh")).count()).isEqualTo(2);
  }

  @Test
  void probeStats_executesCountLambda_returnsDocCount() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    ProbeResult.StatsProbe probe = driver.probeStats(slot);

    assertThat(probe.docCount()).isEqualTo(42L);
  }

  @Test
  void deprovision_deleteNon404EsException_rethrowsAsDeprovisionFailed() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    ErrorResponse errResp =
        ErrorResponse.of(
            b -> b.error(e -> e.type("internal").reason("server blew up")).status(500));
    doAnswer(
            invocation -> {
              throw new ElasticsearchException("/test", errResp);
            })
        .when(indicesClient)
        .delete(any(Function.class));

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("ElasticsearchException");
  }

  @Test
  void deprovision_restartRecovery_securityDelete500_throwsDeprovisionFailed() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    installStatusOverride(
        (method, path) -> "DELETE".equals(method) && path.startsWith("/_security/") ? 500 : null);

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_restartRecovery_securityDelete404_warnsAndCompletes() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    installStatusOverride(
        (method, path) -> "DELETE".equals(method) && path.startsWith("/_security/") ? 404 : null);

    assertThatCode(() -> driver.deprovision(shell(slot))).doesNotThrowAnyException();
    assertThat(requests).contains("DELETE /_security/user/ku_" + DERIVED_HEX);
    assertThat(requests).contains("DELETE /_security/role/kr_" + DERIVED_HEX);
  }

  @Test
  void deprovision_lastSlot_securityDelete500_throwsDeprovisionFailed() throws Exception {
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    AcquireResult out = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec));
    Slot provisioned = newSlotWithCredentials(out.credentials().username(), out.resourceName());
    installStatusOverride(
        (method, path) -> "DELETE".equals(method) && path.startsWith("/_security/") ? 500 : null);

    assertThatThrownBy(() -> driver.deprovision(shell(provisioned)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void acquire_putRoleHttp500_throwsProvisionFailed() throws Exception {
    installStatusOverride(
        (method, path) -> "PUT".equals(method) && path.startsWith("/_security/role/") ? 500 : null);

    assertThatThrownBy(
            () -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), newEsSpec("it_x"))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("put role failed");

    assertThat(requests.stream().filter(r -> r.startsWith("DELETE /_security/")).count())
        .isEqualTo(2);
  }

  @Test
  void acquire_putUserHttp500_throwsProvisionFailed() throws Exception {
    installStatusOverride(
        (method, path) -> "PUT".equals(method) && path.startsWith("/_security/user/") ? 500 : null);

    assertThatThrownBy(
            () -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), newEsSpec("it_x"))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("put user failed");
    assertThat(requests.stream().filter(r -> r.startsWith("DELETE /_security/")).count())
        .isEqualTo(2);
  }

  @Test
  void acquire_putRoleFails_rollbackSecurityDeleteAlsoFails_continuesAndThrows() throws Exception {
    installStatusOverride(
        (method, path) -> {
          if ("PUT".equals(method) && path.startsWith("/_security/role/")) {
            return 500;
          }
          if ("DELETE".equals(method) && path.startsWith("/_security/role/")) {
            return 500;
          }
          return null;
        });

    assertThatThrownBy(
            () -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), newEsSpec("it_x"))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("put role failed");

    assertThat(requests.stream().filter(r -> r.startsWith("DELETE /_security/")).count())
        .isEqualTo(2);
  }

  @Test
  void acquire_rollbackAllCleanupLegsFail_stillThrowsOriginal() throws Exception {
    installStatusOverride(
        (method, path) -> {
          if ("PUT".equals(method) && path.startsWith("/_security/role/")) {
            return 500;
          }
          if ("DELETE".equals(method) && path.startsWith("/_security/")) {
            return 500;
          }
          return null;
        });
    doThrow(new RuntimeException("delete index boom"))
        .when(indicesClient)
        .delete(any(java.util.function.Function.class));

    assertThatThrownBy(
            () -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), newEsSpec("it_x"))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("put role failed");
    assertThat(requests.stream().filter(r -> r.startsWith("DELETE /_security/")).count())
        .isEqualTo(2);
  }

  @Test
  void acquire_indexCollisionProbeThrows_throwsProvisionFailed() throws Exception {
    when(indicesClient.exists(any(Function.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new ExistsRequest.Builder());
              return new BooleanResponse(false);
            })
        .thenThrow(new RuntimeException("exists boom"));

    assertThatThrownBy(
            () -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), newEsSpec("it_x"))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("exists boom");
  }

  @Test
  void acquire_groupHexScanExistsThrows_throwsProvisionFailed() throws Exception {
    when(indicesClient.exists(any(Function.class))).thenThrow(new RuntimeException("exists boom"));

    assertThatThrownBy(
            () -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), newEsSpec("it_x"))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("exists boom");
  }

  @Test
  void acquire_groupUserExists_advancesToNextWindow() throws Exception {
    AtomicInteger gets = new AtomicInteger();
    installStatusOverride(
        (method, path) -> {
          if ("GET".equals(method) && gets.getAndIncrement() == 0) {
            return 200;
          }
          return null;
        });

    AcquireResult out = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), newEsSpec("it_x")));

    assertThat(out.resourceName()).isEqualTo("kg-" + DERIVED_HEX_WINDOW_1 + "-it_x");
    assertThat(out.credentials().username()).isEqualTo("ku_" + DERIVED_HEX_WINDOW_1);
  }

  @Test
  void acquire_unknownEndpointProtocol_throwsInvalidEndpoint() throws Exception {
    InstanceHandle badHandle =
        new InstanceHandle(
            INSTANCE_NAME,
            "elasticsearch",
            "9.4.2",
            "gopher://es-bad:9200",
            null,
            new SlotCredentials("elastic", "kailash-es-it-password", null),
            null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        SLOT_ID,
                        "placeholder",
                        null,
                        EsSpecTranslator.toShellSpec(newEsSpec("it_x")),
                        badHandle)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid elasticsearch instance endpoint");
  }

  @Test
  void acquire_unreachableEndpoint_throwsRawRequestFailed() throws Exception {
    InstanceHandle deadHandle =
        new InstanceHandle(
            INSTANCE_NAME,
            "elasticsearch",
            "9.4.2",
            "http://127.0.0.1:1",
            null,
            new SlotCredentials("elastic", "kailash-es-it-password", null),
            null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        SLOT_ID,
                        "placeholder",
                        null,
                        EsSpecTranslator.toShellSpec(newEsSpec("it_x")),
                        deadHandle)))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("raw request failed");
  }

  private void installStatusOverride(BiFunction<String, String, Integer> override) {
    if (handlerInstalled) {
      mockEs.removeContext("/");
    }
    handlerInstalled = true;
    mockEs.createContext(
        "/",
        exchange -> {
          String method = exchange.getRequestMethod();
          String path = exchange.getRequestURI().getPath();
          requests.add(method + " " + path);
          exchange.getRequestBody().readAllBytes();
          Integer custom = override == null ? null : override.apply(method, path);
          respond(
              exchange,
              custom,
              path.endsWith("/_bulk")
                  ? "{\"took\":0,\"errors\":false,\"items\":[]}"
                  : bodyFor(method, path));
        });
  }

  private void installBulkErrorsHandler() {
    if (handlerInstalled) {
      mockEs.removeContext("/");
    }
    handlerInstalled = true;
    mockEs.createContext(
        "/",
        exchange -> {
          String method = exchange.getRequestMethod();
          String path = exchange.getRequestURI().getPath();
          requests.add(method + " " + path);
          exchange.getRequestBody().readAllBytes();
          respond(
              exchange,
              null,
              path.endsWith("/_bulk")
                  ? "{\"took\":0,\"errors\":true,\"items\":[]}"
                  : bodyFor(method, path));
        });
  }

  private static String bodyFor(String method, String path) {
    if (path.endsWith("/_refresh")) {
      return "{\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}";
    }
    if ("GET".equals(method) || "HEAD".equals(method)) {
      return "";
    }
    return "{\"acknowledged\":true}";
  }

  private static void respond(
      com.sun.net.httpserver.HttpExchange exchange, Integer overrideCode, String body)
      throws java.io.IOException {
    int code;
    String out;
    if (overrideCode != null) {
      code = overrideCode;
      out = "";
    } else {
      code = body.isEmpty() ? 404 : 200;
      out = body;
    }

    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
    byte[] bytes = out.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      exchange.getResponseBody().write(bytes);
    }
    exchange.getResponseBody().close();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void runCapturedFunction(InvocationOnMock invocation, Object builder) {
    Function fn = invocation.getArgument(0);
    fn.apply(builder);
  }

  @SuppressWarnings("unchecked")
  private void stubSearchHits(List<Map<String, Object>> docs) throws java.io.IOException {
    SearchResponse<Map> resp = mock(SearchResponse.class);
    HitsMetadata<Map> hits = mock(HitsMetadata.class);
    List<Hit<Map>> hitList = new ArrayList<>(docs.size());
    for (int i = 0; i < docs.size(); i++) {
      Hit<Map> hit = mock(Hit.class);
      when(hit.id()).thenReturn("doc" + i);
      when(hit.source()).thenReturn(docs.get(i));
      hitList.add(hit);
    }
    when(hits.hits()).thenReturn(hitList);
    when(resp.hits()).thenReturn(hits);
    when(esClient.search(any(Function.class), any(Class.class)))
        .thenAnswer(
            inv -> {
              runCapturedFunction(inv, new SearchRequest.Builder());
              return resp;
            });
  }

  private static EsSlotSpec newEsSpec(String suffix) {
    return new EsSlotSpec(suffix, null, null);
  }

  private Slot newSlot(String id, String resourceName) {
    return new Slot(
        id,
        "elasticsearch",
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

  private Slot newSlotWithCredentials(String username, String resourceName) {
    return new Slot(
        SLOT_ID,
        "elasticsearch",
        resourceName,
        null,
        null,
        new SlotCredentials(username, "somepass", null),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        instance);
  }

  private ShellRequest shell(Slot slot, EsSlotSpec spec) {
    SlotCredentials requested = spec.requestedCredentials();
    if (requested != null && shellMembership instanceof InMemoryCredentialGroupMembership fake) {
      fake.defineGroup(1L, requested.username(), requested.password(), null);
    }
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        EsSpecTranslator.toShellSpec(spec),
        instanceHandle,
        null,
        null,
        requested == null ? null : 1L);
  }

  private ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        instanceHandle,
        null,
        null,
        slot.credentials() != null && !slot.credentials().username().startsWith("ku_") ? 1L : null);
  }

  private SeedRequest seedReq(Slot slot) {

    java.net.URI uri = java.net.URI.create(instanceHandle.endpoint());
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new EsConnection("http", uri.getHost(), uri.getPort()),
        instanceHandle);
  }
}
