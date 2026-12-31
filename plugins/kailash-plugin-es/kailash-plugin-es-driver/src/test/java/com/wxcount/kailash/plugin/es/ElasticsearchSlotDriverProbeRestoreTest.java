/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.HealthStatus;
import co.elastic.clients.elasticsearch.cluster.ElasticsearchClusterClient;
import co.elastic.clients.elasticsearch.cluster.HealthResponse;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.CountResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.es.driver.ElasticsearchSlotDriver;
import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ElasticsearchSlotDriverProbeRestoreTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";
  private static final String DERIVED_HEX = "aaaabbbb";
  private static final String INSTANCE_NAME = "ut-es";

  private ElasticsearchClient esClient;
  private ElasticsearchIndicesClient indicesClient;
  private ElasticsearchClusterClient clusterClient;
  private ExecutorService esExecutor;
  private InstanceCatalog catalog;
  private InstanceHandle instanceHandle;
  private InMemorySnapshotStore snapshotStore;
  private InstanceDescriptor instance;
  private ElasticsearchSlotDriver driver;
  private HttpServer mockEs;

  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final List<String> requestBodies = new CopyOnWriteArrayList<>();

  @BeforeEach
  void setUp() throws Exception {
    mockEs = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    installOkHandler();
    mockEs.start();
    String mockEsEndpoint = "http://127.0.0.1:" + mockEs.getAddress().getPort();

    esClient = mock(ElasticsearchClient.class);
    indicesClient = mock(ElasticsearchIndicesClient.class);
    clusterClient = mock(ElasticsearchClusterClient.class);
    esExecutor = mock(ExecutorService.class);
    when(esClient.indices()).thenReturn(indicesClient);
    when(esClient.cluster()).thenReturn(clusterClient);

    HealthResponse healthResponse = mock(HealthResponse.class);
    when(healthResponse.status()).thenReturn(HealthStatus.Green);
    when(clusterClient.health()).thenReturn(healthResponse);

    when(indicesClient.exists(any(java.util.function.Function.class)))
        .thenReturn(new co.elastic.clients.transport.endpoints.BooleanResponse(false));

    BulkResponse bulkResponse = mock(BulkResponse.class);
    when(bulkResponse.errors()).thenReturn(false);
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

    driver =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new EsPluginProperties(),
            (snapshotStore = new InMemorySnapshotStore()),
            h -> esClient,
            h -> esExecutor);
  }

  private void installOkHandler() {
    mockEs.createContext(
        "/",
        exchange -> {
          String method = exchange.getRequestMethod();
          String path = exchange.getRequestURI().getPath();
          requests.add(method + " " + path);
          byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
          requestBodies.add(new String(bodyBytes, StandardCharsets.UTF_8));
          int code;
          String body;
          if ("GET".equals(method) || "HEAD".equals(method)) {
            code = 404;
            body = "";
          } else if (path.endsWith("/_bulk")) {
            code = 200;
            body = "{\"took\":0,\"errors\":false,\"items\":[]}";
          } else if (path.endsWith("/_refresh")) {
            code = 200;
            body = "{\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}";
          } else {
            code = 200;
            body = "{\"acknowledged\":true}";
          }
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
          byte[] out = body.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(code, out.length == 0 ? -1 : out.length);
          if (out.length > 0) {
            exchange.getResponseBody().write(out);
          }
          exchange.getResponseBody().close();
        });
  }

  @AfterEach
  void stopMockEs() {
    if (mockEs != null) {
      mockEs.stop(0);
    }
  }

  @Test
  void restore_snapshotNotFound_throws() {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    assertThatThrownBy(() -> driver.restoreSameNamespace(seedReq(slot), "es-snap-nonexistent"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot not found");
  }

  @Test
  void restore_afterSnapshot_recreatesIndexAndBulkRestores() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    @SuppressWarnings("unchecked")
    SearchResponse<Map> searchResp = mock(SearchResponse.class);
    @SuppressWarnings("unchecked")
    HitsMetadata<Map> hits = mock(HitsMetadata.class);
    @SuppressWarnings("unchecked")
    Hit<Map> hit = mock(Hit.class);
    when(hit.id()).thenReturn("doc1");
    when(hit.source()).thenReturn(Map.of("k", "v"));
    when(hits.hits()).thenReturn(List.of(hit));
    when(searchResp.hits()).thenReturn(hits);
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(searchResp);

    String indexName = "kg-" + DERIVED_HEX + "-it_x";
    mockEs.removeContext("/");
    mockEs.createContext(
        "/",
        exchange -> {
          String method = exchange.getRequestMethod();
          String path = exchange.getRequestURI().getPath();
          requests.add(method + " " + path);
          byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
          requestBodies.add(new String(bodyBytes, StandardCharsets.UTF_8));
          String body;
          int code;
          if ("GET".equals(method) && path.equals("/" + indexName)) {
            code = 200;
            body = "{\"" + indexName + "\":{\"settings\":{\"number_of_shards\":2}}}";
          } else if ("HEAD".equals(method)) {
            code = 404;
            body = "";
          } else if (path.endsWith("/_bulk")) {
            code = 200;
            body = "{\"took\":0,\"errors\":false,\"items\":[]}";
          } else if (path.endsWith("/_refresh")) {
            code = 200;
            body = "{\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}";
          } else {
            code = 200;
            body = "{\"acknowledged\":true}";
          }
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
          byte[] out = body.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(code, out.length == 0 ? -1 : out.length);
          if (out.length > 0) {
            exchange.getResponseBody().write(out);
          }
          exchange.getResponseBody().close();
        });
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("es-snap-");

    driver.restoreSameNamespace(seedReq(slot), ref);

    String createBody = requestBodies.get(requests.indexOf("PUT /" + indexName));
    assertThat(createBody).contains("number_of_shards").contains("2");

    assertThat(requests).anyMatch(r -> r.endsWith("/_bulk"));
    assertThat(requests).anyMatch(r -> r.endsWith("/_refresh"));
  }

  @Test
  void restore_snapshotWithoutCapturedConfig_recreatesWithBareIndex() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    @SuppressWarnings("unchecked")
    SearchResponse<Map> searchResp = mock(SearchResponse.class);
    @SuppressWarnings("unchecked")
    HitsMetadata<Map> hits = mock(HitsMetadata.class);
    when(hits.hits()).thenReturn(List.of());
    when(searchResp.hits()).thenReturn(hits);
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(searchResp);
    String ref = driver.snapshot(shell(slot));

    driver.restoreSameNamespace(seedReq(slot), ref);

    String createBody = requestBodies.get(requests.indexOf("PUT /kg-" + DERIVED_HEX + "-it_x"));
    assertThat(createBody).isEqualTo("{\"mappings\":{},\"settings\":{}}");
  }

  @Test
  void restore_bulkFailure_throwsRestoreFailed() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    @SuppressWarnings("unchecked")
    SearchResponse<Map> searchResp = mock(SearchResponse.class);
    @SuppressWarnings("unchecked")
    HitsMetadata<Map> hits = mock(HitsMetadata.class);
    @SuppressWarnings("unchecked")
    Hit<Map> hit = mock(Hit.class);
    when(hit.id()).thenReturn("doc1");
    when(hit.source()).thenReturn(Map.of("k", "v"));
    when(hits.hits()).thenReturn(List.of(hit));
    when(searchResp.hits()).thenReturn(hits);
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(searchResp);
    String ref = driver.snapshot(shell(slot));

    mockEs.removeContext("/");
    mockEs.createContext(
        "/",
        exchange -> {
          String method = exchange.getRequestMethod();
          String path = exchange.getRequestURI().getPath();
          requests.add(method + " " + path);
          exchange.getRequestBody().readAllBytes();
          int code = path.endsWith("/_bulk") ? 500 : 200;
          String body = path.endsWith("/_bulk") ? "" : "{\"acknowledged\":true}";
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
          byte[] out = body.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(code, out.length == 0 ? -1 : out.length);
          if (out.length > 0) {
            exchange.getResponseBody().write(out);
          }
          exchange.getResponseBody().close();
        });

    assertThatThrownBy(() -> driver.restoreSameNamespace(seedReq(slot), ref))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void restore_taskThrowsBadRequest_wrapsRestoreFailed() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    @SuppressWarnings("unchecked")
    SearchResponse<Map> searchResp = mock(SearchResponse.class);
    @SuppressWarnings("unchecked")
    HitsMetadata<Map> hits = mock(HitsMetadata.class);
    @SuppressWarnings("unchecked")
    Hit<Map> hit = mock(Hit.class);
    when(hit.id()).thenReturn("doc1");
    when(hit.source()).thenReturn(Map.of("k", "v"));
    when(hits.hits()).thenReturn(List.of(hit));
    when(searchResp.hits()).thenReturn(hits);
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(searchResp);
    String ref = driver.snapshot(shell(slot));

    @SuppressWarnings("unchecked")
    Future<Object> failed = mock(Future.class);
    when(failed.get(anyLong(), any(TimeUnit.class)))
        .thenThrow(
            new ExecutionException(
                new BadRequestException(SystemErrorCode.INVALID_ARGUMENT, "ut-bad")));
    doReturn(failed).when(esExecutor).submit(any(Callable.class));

    assertThatThrownBy(() -> driver.restoreSameNamespace(seedReq(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void probeHealth_futureTimeout_returnsRedAndCancels() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    @SuppressWarnings("unchecked")
    Future<Object> hanging = mock(Future.class);
    when(hanging.get(anyLong(), any(TimeUnit.class))).thenThrow(new TimeoutException());
    doReturn(hanging).when(esExecutor).submit(any(Callable.class));

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.healthDetail()).isEqualTo("red");
    verify(hanging).cancel(true);
  }

  @Test
  void probeStats_futureTimeout_returnsUnknownAndCancels() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    @SuppressWarnings("unchecked")
    Future<Object> hanging = mock(Future.class);
    when(hanging.get(anyLong(), any(TimeUnit.class))).thenThrow(new TimeoutException());
    doReturn(hanging).when(esExecutor).submit(any(Callable.class));

    ProbeResult.StatsProbe probe = driver.probeStats(slot);

    assertThat(probe.docCount()).isEqualTo(-1L);
    verify(hanging).cancel(true);
  }

  @Test
  void probeHealth_ok_returnsHealthProbe() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.healthDetail()).isEqualTo("green");
  }

  @Test
  void probeHealth_failure_returnsRed() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    when(clusterClient.health()).thenThrow(new RuntimeException("conn refused"));

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.healthDetail()).isEqualTo("red");
  }

  @Test
  void probeStats_ok_returnsDocCount() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    CountResponse countResponse = mock(CountResponse.class);
    when(countResponse.count()).thenReturn(42L);
    when(esClient.count(any(java.util.function.Function.class))).thenReturn(countResponse);

    ProbeResult.StatsProbe probe = driver.probeStats(slot);

    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.docCount()).isEqualTo(42L);
  }

  @Test
  void probeStats_failure_returnsUnknown() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    when(esClient.count(any(java.util.function.Function.class)))
        .thenThrow(new RuntimeException("count boom"));

    ProbeResult.StatsProbe probe = driver.probeStats(slot);

    assertThat(probe.docCount()).isEqualTo(-1L);
    assertThat(probe.sizeBytes()).isEqualTo("unknown");
  }

  @Test
  void probeHealth_instanceNotRegistered_propagates() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    when(catalog.require("elasticsearch", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance elasticsearch/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeHealth(slot))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
  }

  @Test
  void probeStats_instanceNotRegistered_propagates() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    when(catalog.require("elasticsearch", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance elasticsearch/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeStats(slot))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
  }

  @Test
  void probeLogs_returnsEmptyEntries() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    ProbeResult.LogsProbe probe = driver.probeLogs(shell(slot), 0, 10, "q");

    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.total()).isZero();
    assertThat(probe.entries()).isEmpty();
  }

  @Test
  void deprovision_deleteIndexFailure_throwsDeprovisionFailed() throws Exception {
    SlotCredentials persisted = new SlotCredentials("ku_" + DERIVED_HEX, "p", null);
    Slot slot =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            "kg-" + DERIVED_HEX + "-it_x",
            null,
            null,
            persisted,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);

    doAnswer(
            invocation -> {
              throw new java.io.IOException("delete boom");
            })
        .when(indicesClient)
        .delete(any(java.util.function.Function.class));

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void snapshot_searchFailure_throwsSnapshotFailed() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenThrow(new RuntimeException("search boom"));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void suffixValidator_nullOrBlank_throws() {
    assertThatThrownBy(() -> EsIndexSuffixValidator.validate(null, "indexSuffix"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> EsIndexSuffixValidator.validate("", "indexSuffix"))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void suffixValidator_tooLong_throws() {
    String tooLong = "a".repeat(244);
    assertThatThrownBy(() -> EsIndexSuffixValidator.validate(tooLong, "indexSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("too long");
  }

  @Test
  void suffixValidator_startsWithHyphenOrUnderscore_throws() {
    assertThatThrownBy(() -> EsIndexSuffixValidator.validate("-abc", "indexSuffix"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> EsIndexSuffixValidator.validate("_abc", "indexSuffix"))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void suffixValidator_valid_returnsSame() {
    assertThat(EsIndexSuffixValidator.validate("it_x-1", "indexSuffix")).isEqualTo("it_x-1");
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
        slot.slotId(), slot.resourceName(), slot.credentials(), mockEsConnection(), instanceHandle);
  }

  private EsConnection mockEsConnection() {
    return new EsConnection("http", "127.0.0.1", mockEs.getAddress().getPort());
  }

  @Test
  void snapshot_capturesIndexConfigIntoPayload() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    String indexConfigJson =
        "{\"mappings\":{\"properties\":{\"name\":{\"type\":\"keyword\"}}},\"settings\":{\"number_of_shards\":\"2\"}}";
    mockEs.createContext(
        "/kg-" + DERIVED_HEX + "-it_x",
        ex -> {
          byte[] body =
              ("{\"kg-" + DERIVED_HEX + "-it_x\":" + indexConfigJson + "}")
                  .getBytes(java.nio.charset.StandardCharsets.UTF_8);
          ex.getResponseHeaders().set("Content-Type", "application/json");
          ex.sendResponseHeaders(200, body.length);
          ex.getResponseBody().write(body);
          ex.close();
        });
    @SuppressWarnings("unchecked")
    SearchResponse<Map> searchResp = mock(SearchResponse.class);
    @SuppressWarnings("unchecked")
    HitsMetadata<Map> hits = mock(HitsMetadata.class);
    when(hits.hits()).thenReturn(List.of());
    when(searchResp.hits()).thenReturn(hits);
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(searchResp);

    String ref = driver.snapshot(shell(slot));

    byte[] payload = snapshotStore.load(ref);
    assertThat(new String(payload, java.nio.charset.StandardCharsets.UTF_8))
        .contains("number_of_shards")
        .contains("2");
  }
}
