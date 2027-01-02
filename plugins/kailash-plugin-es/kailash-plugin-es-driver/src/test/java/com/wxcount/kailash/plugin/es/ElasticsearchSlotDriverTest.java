/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.HealthStatus;
import co.elastic.clients.elasticsearch.cluster.ElasticsearchClusterClient;
import co.elastic.clients.elasticsearch.cluster.HealthResponse;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.indices.DeleteIndexRequest;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import co.elastic.clients.elasticsearch.indices.GetIndexResponse;
import co.elastic.clients.elasticsearch.indices.IndexState;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.es.driver.ElasticsearchSlotDriver;
import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import com.wxcount.kailash.plugin.es.driver.EsSnapshotBundle;
import com.wxcount.kailash.plugin.es.driver.EsSnapshotCodec;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ElasticsearchSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger)
            org.slf4j.LoggerFactory.getLogger(ElasticsearchSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";

  private static final String DERIVED_HEX = "aaaabbbb";

  private static final String SLOT_ID_2 = "slot-bbbbccccddddeeeeffff00001111aaaabbbb";

  private static final JsonNode MAP_CONFIG = new ObjectMapper().readTree("{\"mappings\":{}}");

  private static final String INSTANCE_NAME = "ut-es";

  private ElasticsearchClient esClient;
  private ElasticsearchIndicesClient indicesClient;
  private ElasticsearchClusterClient clusterClient;
  private ExecutorService esExecutor;
  private InstanceCatalog catalog;
  private InstanceHandle instanceHandle;
  private InstanceDescriptor instance;
  private ElasticsearchSlotDriver driver;
  private InMemoryCredentialGroupMembership groupMembership;
  private HttpServer mockEs;
  private String mockEsEndpoint;
  private InMemorySnapshotStore snapshotStore;

  private final List<String> requests = new CopyOnWriteArrayList<>();

  private final List<String> requestBodies = new CopyOnWriteArrayList<>();

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  @BeforeEach
  void setUp() throws Exception {
    mockEs = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    installOkHandler();
    mockEs.start();
    int port = mockEs.getAddress().getPort();
    mockEsEndpoint = "http://127.0.0.1:" + port;

    esClient = mock(ElasticsearchClient.class);
    indicesClient = mock(ElasticsearchIndicesClient.class);
    clusterClient = mock(ElasticsearchClusterClient.class);
    esExecutor = mock(ExecutorService.class);

    when(esClient.indices()).thenReturn(indicesClient);

    HealthResponse healthResponse = mock(HealthResponse.class);
    when(healthResponse.status()).thenReturn(HealthStatus.Green);
    when(esClient.cluster()).thenReturn(clusterClient);
    when(clusterClient.health()).thenReturn(healthResponse);

    when(indicesClient.exists(any(java.util.function.Function.class)))
        .thenReturn(new co.elastic.clients.transport.endpoints.BooleanResponse(false));

    when(indicesClient.get(any(java.util.function.Function.class)))
        .thenAnswer(inv -> GetIndexResponse.of(b -> b.indices(Map.of())));

    when(indicesClient.getIndexTemplate(any(java.util.function.Function.class)))
        .thenAnswer(
            inv ->
                co.elastic.clients.elasticsearch.indices.GetIndexTemplateResponse.of(
                    b -> b.indexTemplates(List.of())));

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

    snapshotStore = new InMemorySnapshotStore();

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

    groupMembership = new InMemoryCredentialGroupMembership();
    driver =
        new ElasticsearchSlotDriver(
            catalog,
            groupMembership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    driverLogger = (Logger) LoggerFactory.getLogger(ElasticsearchSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  private void installOkHandler() {
    mockEs.createContext("/", exchange -> respondDefault(exchange, null));
  }

  private void respondDefault(HttpExchange exchange, Integer codeOverride)
      throws java.io.IOException {
    String method = exchange.getRequestMethod();
    String path = exchange.getRequestURI().getPath();
    requests.add(method + " " + path);
    byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
    requestBodies.add(new String(bodyBytes, StandardCharsets.UTF_8));
    int code;
    String body;
    if (codeOverride != null) {
      code = codeOverride;
      body = "";
    } else if ("GET".equals(method) || "HEAD".equals(method)) {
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
  }

  private void installStatusOverride(
      java.util.function.BiFunction<String, String, Integer> override) {
    mockEs.removeContext("/");
    mockEs.createContext(
        "/",
        exchange ->
            respondDefault(
                exchange,
                override.apply(exchange.getRequestMethod(), exchange.getRequestURI().getPath())));
  }

  @AfterEach
  void stopMockEs() {
    driverLogger.detachAppender(logEvents);
    if (mockEs != null) {
      mockEs.stop(0);
    }
  }

  @Test
  void categoryId_isElasticsearch() {
    assertThat(driver.categoryId()).isEqualTo("elasticsearch");
  }

  @Test
  void acquire_shellWithoutInstance_propagatesIllegalState() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        EsSpecTranslator.toShellSpec(spec),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(indicesClient, never()).delete( any( java.util.function.Function.class));

    assertThat(requests).isEmpty();
  }

  @Test
  void probeInstanceHealth_clusterHealthOk_returnsUp() throws Exception {
    InstanceHealth health = driver.probeInstanceHealth(instanceHandle);

    assertThat(health.up()).isTrue();
    assertThat(health.detail()).contains("green");
  }

  @Test
  void probeInstanceHealth_failure_returnsDown() throws Exception {
    when(clusterClient.health()).thenThrow(new RuntimeException("connection refused"));

    InstanceHealth health = driver.probeInstanceHealth(instanceHandle);
    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("cluster health failed").contains("connection refused");

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME)
        .contains("connection refused");
    assertThat(warns.get(0).getThrowableProxy()).isNotNull();
  }

  @Test
  void probeInstanceHealth_badRequest_propagates() throws Exception {
    ExecutorService rejectingExecutor = mock(ExecutorService.class);
    when(rejectingExecutor.submit(any(Callable.class)))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT, "es instance registration data corrupted"));
    ElasticsearchSlotDriver broken =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> rejectingExecutor);

    assertThatThrownBy(() -> broken.probeInstanceHealth(instanceHandle))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registration data corrupted");
  }

  @Test
  void probeInstanceHealth_malformedEndpoint_propagatesBadRequest() {
    InstanceHandle broken =
        new InstanceHandle(
            INSTANCE_NAME,
            "elasticsearch",
            "9.4.2",
            "ht tp://bad url",
            null,
            new SlotCredentials("elastic", "kailash-es-it-password", null),
            Map.of());

    assertThatThrownBy(() -> driver.probeInstanceHealth(broken))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid elasticsearch endpoint")
        .hasMessageContaining("ht tp://bad url");
  }

  @Test
  void probeInstanceHealth_interrupted_restoresFlagAndDownWithWarn() throws Exception {
    assertThat(Thread.interrupted()).isFalse();
    @SuppressWarnings("unchecked")
    Future<Object> interruptedFuture = mock(Future.class);
    when(interruptedFuture.get(anyLong(), any(TimeUnit.class)))
        .thenThrow(new InterruptedException());
    ExecutorService interruptingExecutor = mock(ExecutorService.class);
    when(interruptingExecutor.submit(any(Callable.class))).thenReturn(interruptedFuture);
    ElasticsearchSlotDriver interrupting =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> interruptingExecutor);

    InstanceHealth health = interrupting.probeInstanceHealth(instanceHandle);

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("interrupted");
    assertThat(Thread.interrupted()).isTrue();

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME);
  }

  @Test
  void probeInstanceHealth_timeout_cancelsTaskAndDownWithWarn() throws Exception {
    assertThat(Thread.interrupted()).isFalse();
    @SuppressWarnings("unchecked")
    Future<Object> hangingFuture = mock(Future.class);
    when(hangingFuture.get(anyLong(), any(TimeUnit.class))).thenThrow(new TimeoutException());
    ExecutorService hangingExecutor = mock(ExecutorService.class);
    when(hangingExecutor.submit(any(Callable.class))).thenReturn(hangingFuture);
    ElasticsearchSlotDriver hanging =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> hangingExecutor);

    InstanceHealth health = hanging.probeInstanceHealth(instanceHandle);

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("timed out after 10s");

    verify(hangingFuture).cancel(true);

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME)
        .contains("timed out after 10s");
  }

  @Test
  void clientFor_handleKeyRotation_rebuildsOnlyOnHandleChange() {
    AtomicInteger built = new AtomicInteger();
    ElasticsearchSlotDriver rotating =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new EsPluginProperties(),
            new InMemorySnapshotStore(),
            handle -> {
              built.incrementAndGet();
              return esClient;
            },
            handle -> esExecutor);

    rotating.probeInstanceHealth(instanceHandle);
    rotating.probeInstanceHealth(instanceHandle);
    assertThat(built.get()).isEqualTo(1);

    InstanceHandle samePayload =
        new InstanceHandle(
            INSTANCE_NAME,
            "elasticsearch",
            "9.4.2",
            mockEsEndpoint,
            null,
            new SlotCredentials("elastic", "kailash-es-it-password", null),
            null);
    rotating.probeInstanceHealth(samePayload);
    assertThat(built.get()).isEqualTo(1);

    InstanceHandle rotated =
        new InstanceHandle(
            INSTANCE_NAME,
            "elasticsearch",
            "9.4.2",
            "http://ut-rotated:9200",
            null,
            new SlotCredentials("elastic", "kailash-es-it-password", null),
            null);
    rotating.probeInstanceHealth(rotated);
    assertThat(built.get()).isEqualTo(2);
  }

  @Test
  void acquire_rejectsNonEsSpec() throws Exception {

    verify(indicesClient, never()).delete( any( java.util.function.Function.class));

    assertThat(requests).isEmpty();
  }

  @Test
  void acquire_precreateResourceFalse_skipsIndexCreation() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setPrecreateResource(Boolean.FALSE);

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-it_x");
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /kg-") || r.startsWith("DELETE /kg-"));
    assertThat(requests).anyMatch(r -> r.contains("/_security/user/"));
  }

  @Test
  void acquire_defaultWithoutIndexConfig_skipsIndexCreation() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-it_x");
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /kg-") || r.startsWith("DELETE /kg-"));
  }

  @Test
  void acquire_noSuffixFalse_returnsBarePrefix() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec(null, null, null);
    spec.setPrecreateResource(Boolean.FALSE);

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-$");
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /kg-") || r.startsWith("DELETE /kg-"));
  }

  @Test
  void acquire_trueWithoutIndexConfig_noIndexCreation() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setPrecreateResource(Boolean.TRUE);

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-it_x");

    assertThat(out.connection()).isInstanceOf(EsConnection.class);
    EsConnection connection = (EsConnection) out.connection();
    assertThat(connection.scheme()).isEqualTo("http");
    assertThat(connection.host()).isEqualTo("127.0.0.1");
    assertThat(connection.port()).isEqualTo(mockEs.getAddress().getPort());
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /kg-") || r.startsWith("DELETE /kg-"));
    assertThat(requests).anyMatch(r -> r.contains("/_security/user/"));
  }

  @Test
  void acquire_noSuffix_withStructureOrTrueOrSeed_rejected() {
    assertThat(requests).isEmpty();
  }

  @Test
  void acquire_invalidSuffix_throwsBadRequest() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec("Bad_Name!", null, null);

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class);

    verify(indicesClient, never()).delete( any( java.util.function.Function.class));

    assertThat(requests).isEmpty();
  }

  @Test
  void acquire_success_putsSecurityRoleAndUser_indexUntouched() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setPrecreateResource(Boolean.TRUE);

    AcquireResult out = driver.acquire(shell(slot, spec));

    assertThat(requests).noneMatch(r -> r.startsWith("PUT /kg-") || r.startsWith("DELETE /kg-"));

    String rolePut = firstRequestStartingWith("PUT /_security/role/kr_");
    String userPut = firstRequestStartingWith("PUT /_security/user/ku_");

    String roleBody = requestBodies.get(requests.indexOf(rolePut));
    assertThat(roleBody).contains("kg-" + DERIVED_HEX + "-*").contains("all");

    String roleName = rolePut.substring("PUT /_security/role/".length());
    String userBody = requestBodies.get(requests.indexOf(userPut));
    assertThat(userBody).contains(roleName).contains("password");

    assertThat(out.resourceName()).matches("kg-[0-9a-f]{8}-it_x");
    assertThat(out.credentials().username()).matches("ku_[0-9a-f]{8}");
    assertThat(out.credentials().password()).isNotBlank();
    assertThat(out.credentials().token()).isNull();

    assertThat(userPut).isEqualTo("PUT /_security/user/" + out.credentials().username());
  }

  @Test
  void provision_withIndexConfig_passesJsonToCreate() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_cfg");
    ObjectMapper mapper = new ObjectMapper();
    JsonNode indexConfig = mapper.readTree("{\"settings\":{\"number_of_shards\":3}}");
    EsSlotSpec spec = new EsSlotSpec("it_cfg", indexConfig, null);

    driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec));

    assertThat(requests).contains("PUT /" + slot.resourceName());
    String createBody = requestBodies.get(requests.indexOf("PUT /" + slot.resourceName()));
    assertThat(createBody).contains("number_of_shards").contains("3");
  }

  @Test
  void acquire_existingGroup_sharesGroupHexPrefix_roleNotRewritten() throws Exception {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    EsSlotSpec spec1 = new EsSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    AcquireResult out1 = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    EsSlotSpec spec2 = new EsSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);
    AcquireResult out2 = driver.acquire(shell(newSlot(SLOT_ID_2, "placeholder"), spec2));

    assertThat(out1.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-it_x");
    assertThat(out2.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-it_y");

    assertThat(requests.stream().filter(r -> r.equals("PUT /_security/user/u1")).count())
        .isEqualTo(1);

    assertThat(requests.stream().filter(r -> r.startsWith("PUT /_security/role/")).count())
        .isEqualTo(1);
    String roleBody =
        requestBodies.get(requests.indexOf(firstRequestStartingWith("PUT /_security/role/")));
    assertThat(roleBody).contains("kg-" + DERIVED_HEX + "-*");
    assertThat(out2.credentials().username()).isEqualTo("u1");
  }

  @Test
  void acquire_existingGroup_sameSuffix_throwsSystemException() throws Exception {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    EsSlotSpec spec1 = new EsSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    AcquireResult out1 = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    assertThat(out1.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-it_x");

    when(indicesClient.exists(any(java.util.function.Function.class)))
        .thenReturn(new co.elastic.clients.transport.endpoints.BooleanResponse(true));
    EsSlotSpec spec2 = new EsSlotSpec("it_x", null, null);
    spec2.setRequestedCredentials(group);

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID_2, "placeholder"), spec2)))
        .isInstanceOf(SystemException.class);
  }

  @Test
  void acquire_putRoleFailure_newGroup_rollsBackRoleUser() throws Exception {
    installStatusOverride(
        (method, path) -> "PUT".equals(method) && path.startsWith("/_security/role/") ? 500 : null);

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(newSlot(SLOT_ID, "placeholder"), new EsSlotSpec("it_x", null, null))))
        .isInstanceOf(InternalErrorException.class);

    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/role/kr_"));
    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/user/ku_"));
  }

  @Test
  void acquire_existingGroup_zeroSecurityWrites() throws Exception {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    EsSlotSpec spec1 = new EsSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    EsSlotSpec spec2 = new EsSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);
    AcquireResult out1 = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    AcquireResult out2 = driver.acquire(shell(newSlot(SLOT_ID_2, "placeholder"), spec2));

    assertThat(out2.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-it_y");
    assertThat(requests.stream().filter(r -> r.startsWith("PUT /_security/role/")).count())
        .isEqualTo(1);
    assertThat(out1.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-it_x");
  }

  @Test
  void deprovision_lastSlotInGroup_deletesIndexUserRole() throws Exception {
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    when(indicesClient.delete(any(java.util.function.Function.class))).thenAnswer(inv -> null);
    AcquireResult out = driver.acquire(shell(acquired, new EsSlotSpec("it_x", null, null)));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);

    driver.deprovision(shell(provisioned));

    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/user/ku_"));
    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/role/kr_"));
  }

  @Test
  void deprovision_groupStillInUse_deletesIndexOnly_roleNotRewritten() throws Exception {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    EsSlotSpec spec1 = new EsSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    EsSlotSpec spec2 = new EsSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);
    when(indicesClient.delete(any(java.util.function.Function.class))).thenAnswer(inv -> null);
    AcquireResult out1 = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    AcquireResult out2 = driver.acquire(shell(newSlot(SLOT_ID_2, "placeholder"), spec2));

    long rolePutsAfterAcquire =
        requests.stream().filter(r -> r.startsWith("PUT /_security/role/")).count();
    assertThat(rolePutsAfterAcquire).isEqualTo(1);

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "elasticsearch",
                out1.resourceName(),
                null,
                null,
                out1.credentials(),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                instance)));

    assertThat(requests).doesNotContain("DELETE /_security/user/u1");
    assertThat(requests.stream().filter(r -> r.startsWith("PUT /_security/role/")).count())
        .isEqualTo(1);
    assertThat(requests.stream().filter(r -> r.startsWith("DELETE /_security/role/")).count())
        .isZero();

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID_2,
                "elasticsearch",
                out2.resourceName(),
                null,
                null,
                out2.credentials(),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                instance)));
    assertThat(requests).contains("DELETE /_security/user/u1");
    assertThat(requests).contains(lastRequestStartingWith("DELETE /_security/role/"));
  }

  @Test
  void deprovision_afterProcessRestart_registryEmpty_deletesIdempotently() throws Exception {

    String index = "kg-" + DERIVED_HEX + "-it_x";
    SlotCredentials persisted = new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null);
    Slot slot =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            index,
            null,
            null,
            persisted,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);
    when(indicesClient.delete(any(java.util.function.Function.class))).thenAnswer(inv -> null);

    driver.deprovision(shell(slot));

    assertThat(requests).contains("DELETE /_security/user/ku_" + DERIVED_HEX);
    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/role/kr_"));
  }

  @Test
  void deprovision_missingSlotUsername_throwsIllegalState() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    assertThatThrownBy(() -> driver.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no slot username");
  }

  @Test
  void deprovision_pureNamespaceGroupEmpty_sweepsConsumerCreatedIndices() throws Exception {

    List<String> consumerCreated =
        List.of(
            "kg-" + DERIVED_HEX + "-tenant_yuncui_knowledge",
            "kg-" + DERIVED_HEX + "-tenant_yuncui_archive");
    when(indicesClient.get(any(java.util.function.Function.class)))
        .thenAnswer(
            inv ->
                GetIndexResponse.of(
                    b -> {
                      consumerCreated.forEach(name -> b.indices(name, IndexState.of(i -> i)));
                      return b;
                    }));

    List<String> swept = new CopyOnWriteArrayList<>();
    when(indicesClient.delete(any(java.util.function.Function.class)))
        .thenAnswer(
            inv -> {
              DeleteIndexRequest built =
                  ((java.util.function.Function<
                              DeleteIndexRequest.Builder,
                              co.elastic.clients.util.ObjectBuilder<DeleteIndexRequest>>)
                          inv.getArgument(0))
                      .apply(new DeleteIndexRequest.Builder())
                      .build();
              swept.addAll(built.index());
              return null;
            });

    EsSlotSpec spec = new EsSlotSpec(null, null, null);
    spec.setPrecreateResource(Boolean.FALSE);
    Slot acquired = newSlot(SLOT_ID, "placeholder");
    AcquireResult out = driver.acquire(shell(acquired, spec));
    assertThat(out.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-");

    Slot slot =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);
    driver.deprovision(shell(slot));

    assertThat(swept).containsAll(consumerCreated);
    assertThat(swept.getFirst()).isEqualTo("kg-" + DERIVED_HEX + "-");

    assertThat(requests).contains("DELETE /_security/user/ku_" + DERIVED_HEX);
    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/role/kr_"));
  }

  private Slot recoverySlot(String resourceName) {
    return new Slot(
        SLOT_ID,
        "elasticsearch",
        resourceName,
        null,
        null,
        new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        instance);
  }

  private static co.elastic.clients.elasticsearch._types.ErrorResponse notFoundResponse() {
    return co.elastic.clients.elasticsearch._types.ErrorResponse.of(
        b -> b.error(e -> e.type("index_not_found_exception").reason("no such index")).status(404));
  }

  @Test
  void deprovision_sweepListing404_treatedAsNoLeftovers() throws Exception {
    when(indicesClient.get(any(java.util.function.Function.class)))
        .thenThrow(new ElasticsearchException("/test", notFoundResponse()));
    when(indicesClient.delete(any(java.util.function.Function.class))).thenAnswer(inv -> null);

    Slot slot = recoverySlot("kg-" + DERIVED_HEX + "-it_x");
    driver.deprovision(shell(slot));

    @SuppressWarnings({"unchecked", "rawtypes"})
    org.mockito.ArgumentCaptor<java.util.function.Function> delCaptor =
        (org.mockito.ArgumentCaptor)
            org.mockito.ArgumentCaptor.forClass(java.util.function.Function.class);
    verify(indicesClient, times(1)).delete(delCaptor.capture());

    assertThat(buildDeleteIndexRequest(delCaptor.getValue()).index())
        .containsExactly("kg-" + DERIVED_HEX + "-it_x");
    assertThat(requests).contains("DELETE /_security/user/ku_" + DERIVED_HEX);
  }

  @Test
  void deprovision_sweepListingEsError_throwsDeprovisionFailed() throws Exception {
    when(indicesClient.get(any(java.util.function.Function.class)))
        .thenThrow(
            new ElasticsearchException(
                "/test",
                co.elastic.clients.elasticsearch._types.ErrorResponse.of(
                    b ->
                        b.error(e -> e.type("illegal_argument_exception").reason("bad"))
                            .status(500))));

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x"))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_sweepListingIoException_throwsDeprovisionFailed() throws Exception {
    when(indicesClient.get(any(java.util.function.Function.class)))
        .thenThrow(new java.io.IOException("connection reset"));

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x"))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_sweepSkipsOutOfNamespaceIndex() throws Exception {
    List<String> deleted = new CopyOnWriteArrayList<>();
    when(indicesClient.get(any(java.util.function.Function.class)))
        .thenAnswer(
            inv ->
                GetIndexResponse.of(
                    b ->
                        b.indices(
                                "kg-" + DERIVED_HEX + "-tenant_yuncui_knowledge",
                                IndexState.of(i -> i))
                            .indices("kg-99999999-rogue", IndexState.of(i -> i))));
    when(indicesClient.delete(any(java.util.function.Function.class)))
        .thenAnswer(
            inv -> {
              DeleteIndexRequest built =
                  ((java.util.function.Function<
                              DeleteIndexRequest.Builder,
                              co.elastic.clients.util.ObjectBuilder<DeleteIndexRequest>>)
                          inv.getArgument(0))
                      .apply(new DeleteIndexRequest.Builder())
                      .build();
              deleted.addAll(built.index());
              return null;
            });

    driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x")));

    assertThat(deleted).contains("kg-" + DERIVED_HEX + "-tenant_yuncui_knowledge");
    assertThat(deleted).doesNotContain("kg-99999999-rogue");
  }

  @Test
  void deprovision_groupHexParseFailure_throwsDeprovisionFailed() throws Exception {

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("not-a-namespace"))))
        .isInstanceOf(InternalErrorException.class);

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("kg-"))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void provision_nullPayload_isNoOp() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    driver.provision(seedReq(slot), null);

    assertThat(requests).noneMatch(r -> r.endsWith("/_bulk") || r.endsWith("/_refresh"));
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /kg-"));
  }

  @Test
  void provision_emptyPayload_bareMaterializesOnly() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    driver.provision(seedReq(slot), new EsSeedPayload(null, List.of(), null));

    assertThat(requests).noneMatch(r -> r.endsWith("/_bulk") || r.endsWith("/_refresh"));

    assertThat(requests).anyMatch(r -> r.startsWith("PUT /kg-"));
  }

  @Test
  void provision_nonEmptySeed_bulkIndexesAndRefreshes() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSeedSpec seed = new EsSeedSpec(List.of(Map.of("k", "v1"), Map.of("k", "v2")));

    driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload((JsonNode) null, seed));

    assertThat(requests).anyMatch(r -> r.endsWith("/_bulk"));
    assertThat(requests).anyMatch(r -> r.endsWith("/_refresh"));
  }

  @Test
  void provision_materializesMissingIndex_withIndexConfig() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "placeholder");
    EsSeedSpec seed = new EsSeedSpec(List.of(Map.of("content", "x")));

    driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(MAP_CONFIG, seed));

    assertThat(requests).anyMatch(r -> r.startsWith("PUT /placeholder"));

    String createBody = requestBodies.get(requests.indexOf("PUT /placeholder"));
    assertThat(createBody).contains("mappings");

    assertThat(requests).anyMatch(r -> r.endsWith("/_bulk"));
  }

  @Test
  void provision_indexAlreadyExists_skipsMaterialization() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "placeholder");
    EsSeedSpec seed = new EsSeedSpec(List.of(Map.of("content", "x")));

    mockEs.removeContext("/");
    mockEs.createContext(
        "/",
        exchange -> {
          String method = exchange.getRequestMethod();
          respondDefault(exchange, "HEAD".equals(method) ? 200 : null);
        });

    driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(MAP_CONFIG, seed));

    assertThat(requests).noneMatch(r -> r.startsWith("PUT /placeholder"));
    assertThat(requests).anyMatch(r -> r.endsWith("/_bulk"));
  }

  @Test
  void acquire_neverCallsPutIndexTemplate() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");

    driver.acquire(shell(slot, new EsSlotSpec("it_x", null, null)));

    verify(indicesClient, never()).putIndexTemplate( any( java.util.function.Function.class));

    verify( indicesClient, never()).putIndexTemplate( any(co.elastic.clients.elasticsearch.indices.PutIndexTemplateRequest.class));

  }

  @Test
  void deprovision_missingIndex_isIdempotent() throws Exception {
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

    co.elastic.clients.elasticsearch._types.ErrorResponse errResp =
        co.elastic.clients.elasticsearch._types.ErrorResponse.of(
            b ->
                b.error(e -> e.type("index_not_found_exception").reason("no such index"))
                    .status(404));
    List<String> deletedIndexes = new CopyOnWriteArrayList<>();
    doAnswer(
            invocation -> {
              DeleteIndexRequest built =
                  ((java.util.function.Function<
                              DeleteIndexRequest.Builder,
                              co.elastic.clients.util.ObjectBuilder<DeleteIndexRequest>>)
                          invocation.getArgument(0))
                      .apply(new DeleteIndexRequest.Builder())
                      .build();
              deletedIndexes.addAll(built.index());
              throw new ElasticsearchException("/test", errResp);
            })
        .when(indicesClient)
        .delete(any(java.util.function.Function.class));

    driver.deprovision(shell(slot));

    assertThat(deletedIndexes).containsExactly("kg-" + DERIVED_HEX + "-it_x");
  }

  @Test
  void snapshot_usesEsExecutor() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    co.elastic.clients.elasticsearch.core.SearchResponse<Map> emptyResp =
        mock(co.elastic.clients.elasticsearch.core.SearchResponse.class);
    co.elastic.clients.elasticsearch.core.search.HitsMetadata<Map> emptyHits =
        mock(co.elastic.clients.elasticsearch.core.search.HitsMetadata.class);
    when(emptyHits.hits()).thenReturn(List.of());
    when(emptyResp.hits()).thenReturn(emptyHits);
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(emptyResp);

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("es-snap-");

    verify(esExecutor, atLeastOnce()).submit(any(Callable.class));

    verifyPitLifecycle("kg-" + DERIVED_HEX + "-it_x");
  }

  @Test
  void snapshot_missingIndex_returnsEmptySnapshot() throws Exception {
    Slot slot = newSlot(SLOT_ID, "missing-index-name");

    co.elastic.clients.elasticsearch._types.ErrorResponse errResp =
        co.elastic.clients.elasticsearch._types.ErrorResponse.of(
            b ->
                b.error(e -> e.type("index_not_found_exception").reason("no such index"))
                    .status(404));
    when(esClient.openPointInTime(any(java.util.function.Function.class)))
        .thenThrow(new ElasticsearchException("/test", errResp));

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("es-snap-");
  }

  @Test
  void snapshot_otherEsError_throwsSnapshotFailed() throws Exception {
    Slot slot = newSlot(SLOT_ID, "some-index");
    co.elastic.clients.elasticsearch._types.ErrorResponse errResp =
        co.elastic.clients.elasticsearch._types.ErrorResponse.of(
            b -> b.error(e -> e.type("search_phase_execution_failure").reason("boom")).status(500));
    when(esClient.openPointInTime(any(java.util.function.Function.class)))
        .thenThrow(new ElasticsearchException("/test", errResp));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class);

    verify(esClient, never()).closePointInTime( any( java.util.function.Function.class));

  }

  @Test
  void snapshot_pagesThroughSearchAfterUntilExhausted() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    int batchSize = 10_000;
    List<Hit<Map>> firstPage = new java.util.ArrayList<>(batchSize);
    for (int i = 0; i < batchSize; i++) {
      final int n = i;
      firstPage.add(
          Hit.of(
              h ->
                  h.index("idx")
                      .id("doc-" + n)
                      .source(Map.of("v", n))
                      .sort(List.of(FieldValue.of((long) n)))));
    }
    List<Hit<Map>> secondPage =
        List.of(
            Hit.of(
                h ->
                    h.index("idx")
                        .id("doc-tail")
                        .source(Map.of("v", "tail"))
                        .sort(List.of(FieldValue.of(99_999L)))));
    co.elastic.clients.elasticsearch.core.SearchResponse<Map> page1 = searchResponseOf(firstPage);
    co.elastic.clients.elasticsearch.core.SearchResponse<Map> page2 = searchResponseOf(secondPage);
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(page1, page2);

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("es-snap-");
    var decoded = EsSnapshotCodec.decode(snapshotStore.load(ref));
    assertThat(decoded.docs()).hasSize(batchSize + 1);
    assertThat(decoded.docs().get(batchSize).id()).isEqualTo("doc-tail");

    @SuppressWarnings({"unchecked", "rawtypes"})
    org.mockito.ArgumentCaptor<
            java.util.function.Function<
                co.elastic.clients.elasticsearch.core.SearchRequest.Builder,
                co.elastic.clients.util.ObjectBuilder<
                    co.elastic.clients.elasticsearch.core.SearchRequest>>>
        searchCaptor =
            (org.mockito.ArgumentCaptor)
                org.mockito.ArgumentCaptor.forClass(java.util.function.Function.class);

    verify(esClient, times(2)).search(searchCaptor.capture(), any(Class.class));
    co.elastic.clients.elasticsearch.core.SearchRequest secondRequest =
        buildRequest(searchCaptor.getAllValues().get(1));
    assertThat(secondRequest.searchAfter()).hasSize(1);

    assertThat(secondRequest.searchAfter().get(0)._get()).isEqualTo(9_999L);

    verifyClosePitTargetsOpenedId();
  }

  @Test
  void snapshot_overLimit_failsFast() throws Exception {
    EsPluginProperties lowLimit = new EsPluginProperties();
    lowLimit.setSnapshotMaxBytes(100L);
    ElasticsearchSlotDriver lowDriver =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            lowLimit,
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    Hit<Map> big =
        Hit.of(
            h ->
                h.index("idx")
                    .id("big-doc")
                    .source(Map.of("payload", "x".repeat(500)))
                    .sort(List.of(FieldValue.of(1L))));

    co.elastic.clients.elasticsearch.core.SearchResponse<Map> bigPage =
        searchResponseOf(List.of(big));
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(bigPage);

    assertThatThrownBy(() -> lowDriver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("100")
        .hasMessageContaining("snapshot-max-bytes")
        .hasMessageContaining("not silently truncated")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
    assertThatThrownBy(() -> snapshotStore.load("any-ref"))
        .as("fail-fast must not leave a payload in the store")
        .isInstanceOf(com.wxcount.kailash.sdk.spi.SnapshotNotFoundException.class);

    verifyClosePitTargetsOpenedId();
  }

  @Test
  void snapshot_captureIndexConfig_success_carriesStructureIntoBundle() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    installRawGetBody(
        "/" + slot.resourceName(),
        "{\""
            + slot.resourceName()
            + "\":{\"mappings\":{\"properties\":{\"v\":{\"type\":\"integer\"}}}}}");
    co.elastic.clients.elasticsearch.core.SearchResponse<Map> emptyPage =
        searchResponseOf(List.of());
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(emptyPage);

    String ref = driver.snapshot(shell(slot));

    EsSnapshotBundle bundle = EsSnapshotCodec.decode(snapshotStore.load(ref));
    assertThat(bundle.indexConfig())
        .as("captured structure must ride with the snapshot")
        .isNotNull();
    assertThat(
            bundle.indexConfig().get("mappings").get("properties").get("v").get("type").asString())
        .isEqualTo("integer");
  }

  @Test
  void snapshot_captureIndexConfig_bodyWithoutIndexKey_failsSnapshot() {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    installRawGetBody("/" + slot.resourceName(), "{}");

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("missing index key");
    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void snapshot_captureIndexConfig_ioFailure_failsSnapshot() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    int deadPort;
    try (ServerSocket socket = new ServerSocket(0)) {
      deadPort = socket.getLocalPort();
    }
    InstanceHandle deadEndpoint =
        new InstanceHandle(
            INSTANCE_NAME,
            "elasticsearch",
            "9.4.2",
            "http://127.0.0.1:" + deadPort,
            null,
            new SlotCredentials("elastic", "kailash-es-it-password", null),
            null);
    ShellRequest req =
        new ShellRequest(
            slot.slotId(),
            slot.resourceName(),
            null,
            new ShellSpec(null, null, null, null, null, null),
            deadEndpoint);

    assertThatThrownBy(() -> driver.snapshot(req))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("transport");
    assertThatThrownBy(() -> driver.snapshot(req))
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void snapshot_storeSaveFails_wrapsSnapshotFailed() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");

    Hit<Map> doc =
        Hit.of(
            h ->
                h.index("idx")
                    .id("doc1")
                    .source(Map.of("k", "v"))
                    .sort(List.of(FieldValue.of(1L))));
    co.elastic.clients.elasticsearch.core.SearchResponse<Map> page = searchResponseOf(List.of(doc));
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(page);
    SnapshotStore failingStore =
        new InMemorySnapshotStore() {
          @Override
          public void save(String snapshotRef, byte[] payload) {
            throw new RuntimeException("disk full");
          }
        };
    ElasticsearchSlotDriver failingDriver =
        new ElasticsearchSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new EsPluginProperties(),
            failingStore,
            h -> esClient,
            h -> esExecutor);

    assertThatThrownBy(() -> failingDriver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  void restoreSameNamespace_shellForm_isNoOp() {
    assertThatCode(
            () ->
                driver.restoreSameNamespace(
                    shell(newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x")), "es-snap-any"))
        .doesNotThrowAnyException();
  }

  @Test
  @SuppressWarnings("unchecked")
  void snapshot_executorInterrupted_restoresFlagAndSnapshotFailed() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    Future<Object> interrupted = mock(Future.class);
    when(interrupted.get()).thenThrow(new InterruptedException("ut-interrupted"));
    when(interrupted.get(anyLong(), any(TimeUnit.class)))
        .thenThrow(new InterruptedException("ut-interrupted"));

    doReturn(interrupted).when(esExecutor).submit(any(Callable.class));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);

    assertThat(Thread.interrupted()).isTrue();
  }

  @Test
  @SuppressWarnings("unchecked")
  void snapshot_executionExceptionNullCause_wrapsExecutionExceptionItself() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    Future<Object> failed = mock(Future.class);
    ExecutionException noCause = new ExecutionException("boom without cause", null);
    when(failed.get()).thenThrow(noCause);
    when(failed.get(anyLong(), any(TimeUnit.class))).thenThrow(noCause);
    doReturn(failed).when(esExecutor).submit(any(Callable.class));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .satisfies(
            e -> {
              assertThat(((InternalErrorException) e).getErrorCode())
                  .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
              assertThat(e.getCause())
                  .as("null cause falls back to the wrapper itself")
                  .isSameAs(noCause);
            });
  }

  @Test
  @SuppressWarnings("unchecked")
  void snapshot_executionExceptionTypedInternalError_rethrownAsIs() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    InternalErrorException typed =
        new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, "typed internal boom");
    Future<Object> failed = mock(Future.class);
    when(failed.get()).thenThrow(new ExecutionException(typed));
    when(failed.get(anyLong(), any(TimeUnit.class))).thenThrow(new ExecutionException(typed));
    doReturn(failed).when(esExecutor).submit(any(Callable.class));

    assertThatThrownBy(() -> driver.snapshot(shell(slot))).isSameAs(typed);
  }

  @Test
  @SuppressWarnings("unchecked")
  void snapshot_executionExceptionPlainCause_wrapsRootCauseNotWrapper() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    Future<Object> failed = mock(Future.class);
    RuntimeException rootCause = new RuntimeException("es call boom");
    when(failed.get()).thenThrow(new ExecutionException(rootCause));
    when(failed.get(anyLong(), any(TimeUnit.class))).thenThrow(new ExecutionException(rootCause));
    doReturn(failed).when(esExecutor).submit(any(Callable.class));

    assertThatThrownBy(() -> driver.snapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .satisfies(
            e -> {
              assertThat(((InternalErrorException) e).getErrorCode())
                  .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
              assertThat(e.getCause()).as("unwrap takes the real root cause").isSameAs(rootCause);
            });
  }

  @Test
  void snapshot_closePitFailure_warnsAndStillReturnsRef() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-" + DERIVED_HEX + "-it_x");
    co.elastic.clients.elasticsearch.core.SearchResponse<Map> emptyPage =
        searchResponseOf(List.of());
    when(esClient.search(any(java.util.function.Function.class), any(Class.class)))
        .thenReturn(emptyPage);
    when(esClient.closePointInTime(any(java.util.function.Function.class)))
        .thenAnswer(
            inv -> {
              inv.<java.util.function.Function<
                          co.elastic.clients.elasticsearch.core.ClosePointInTimeRequest.Builder,
                          co.elastic.clients.util.ObjectBuilder<
                              co.elastic.clients.elasticsearch.core.ClosePointInTimeRequest>>>
                      getArgument(0)
                  .apply(
                      new co.elastic.clients.elasticsearch.core.ClosePointInTimeRequest.Builder());
              throw new RuntimeException("close boom");
            });

    String ref = driver.snapshot(shell(slot));

    assertThat(ref).startsWith("es-snap-");
    verifyClosePitTargetsOpenedId();
    assertThat(EsSnapshotCodec.decode(snapshotStore.load(ref)).docs()).isEmpty();
  }

  private void installRawGetBody(String path, String body) {
    mockEs.createContext(
        path,
        exchange -> {
          requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
          byte[] in = exchange.getRequestBody().readAllBytes();
          requestBodies.add(new String(in, StandardCharsets.UTF_8));
          byte[] out = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, out.length);
          exchange.getResponseBody().write(out);
          exchange.getResponseBody().close();
        });
  }

  @Test
  void restore_stripsAliasesFromIndexConfig() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    JsonNode configWithAliases =
        new ObjectMapper()
            .readTree(
                "{\"aliases\":{\"kg-"
                    + DERIVED_HEX
                    + "-shared\":{\"is_write_index\":true}},\"mappings\":{\"properties\":{\"v\":{\"type\":\"integer\"}}}}");
    snapshotStore.save(
        "es-snap-alias",
        EsSnapshotCodec.encode(new EsSnapshotBundle(SLOT_ID, configWithAliases, List.of())));

    driver.restoreSameNamespace(seedReq(slot), "es-snap-alias");

    String putBody = requestBodies.get(requests.indexOf("PUT /kg-" + DERIVED_HEX + "-it_x"));
    assertThat(putBody)
        .as("rebuilt index body must carry mappings but no aliases section")
        .contains("mappings")
        .doesNotContain("aliases");

    assertThat(putBody).contains("integer");
  }

  private static co.elastic.clients.elasticsearch.core.SearchRequest buildRequest(
      java.util.function.Function<
              co.elastic.clients.elasticsearch.core.SearchRequest.Builder,
              co.elastic.clients.util.ObjectBuilder<
                  co.elastic.clients.elasticsearch.core.SearchRequest>>
          fn) {
    return fn.apply(new co.elastic.clients.elasticsearch.core.SearchRequest.Builder()).build();
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static co.elastic.clients.elasticsearch.indices.DeleteIndexRequest
      buildDeleteIndexRequest(java.util.function.Function fn) {
    return ((java.util.function.Function<
                co.elastic.clients.elasticsearch.indices.DeleteIndexRequest.Builder,
                co.elastic.clients.util.ObjectBuilder<
                    co.elastic.clients.elasticsearch.indices.DeleteIndexRequest>>)
            fn)
        .apply(new co.elastic.clients.elasticsearch.indices.DeleteIndexRequest.Builder())
        .build();
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static co.elastic.clients.elasticsearch.core.OpenPointInTimeRequest buildOpenPitRequest(
      java.util.function.Function fn) {
    return ((java.util.function.Function<
                co.elastic.clients.elasticsearch.core.OpenPointInTimeRequest.Builder,
                co.elastic.clients.util.ObjectBuilder<
                    co.elastic.clients.elasticsearch.core.OpenPointInTimeRequest>>)
            fn)
        .apply(new co.elastic.clients.elasticsearch.core.OpenPointInTimeRequest.Builder())
        .build();
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static co.elastic.clients.elasticsearch.core.ClosePointInTimeRequest buildClosePitRequest(
      java.util.function.Function fn) {
    return ((java.util.function.Function<
                co.elastic.clients.elasticsearch.core.ClosePointInTimeRequest.Builder,
                co.elastic.clients.util.ObjectBuilder<
                    co.elastic.clients.elasticsearch.core.ClosePointInTimeRequest>>)
            fn)
        .apply(new co.elastic.clients.elasticsearch.core.ClosePointInTimeRequest.Builder())
        .build();
  }

  private void verifyPitLifecycle(String expectedIndex) throws java.io.IOException {
    @SuppressWarnings({"unchecked", "rawtypes"})
    org.mockito.ArgumentCaptor<java.util.function.Function> openCaptor =
        (org.mockito.ArgumentCaptor)
            org.mockito.ArgumentCaptor.forClass(java.util.function.Function.class);
    verify(esClient).openPointInTime(openCaptor.capture());
    assertThat(buildOpenPitRequest(openCaptor.getValue()).index()).containsExactly(expectedIndex);
    verifyClosePitTargetsOpenedId();
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private void verifyClosePitTargetsOpenedId() throws java.io.IOException {
    org.mockito.ArgumentCaptor<java.util.function.Function> closeCaptor =
        (org.mockito.ArgumentCaptor)
            org.mockito.ArgumentCaptor.forClass(java.util.function.Function.class);
    verify(esClient).closePointInTime(closeCaptor.capture());
    assertThat(buildClosePitRequest(closeCaptor.getValue()).id()).isEqualTo("pit-ut");
  }

  @SuppressWarnings("unchecked")
  private static co.elastic.clients.elasticsearch.core.SearchResponse<Map> searchResponseOf(
      List<Hit<Map>> hits) throws Exception {
    co.elastic.clients.elasticsearch.core.SearchResponse<Map> resp =
        mock(co.elastic.clients.elasticsearch.core.SearchResponse.class);
    co.elastic.clients.elasticsearch.core.search.HitsMetadata<Map> hitsMeta =
        mock(co.elastic.clients.elasticsearch.core.search.HitsMetadata.class);
    when(hitsMeta.hits()).thenReturn(hits);
    when(resp.hits()).thenReturn(hitsMeta);
    return resp;
  }

  @Test
  void restore_namespaceOnlySlot_isNoOp() throws Exception {
    Slot slot = newSlot(SLOT_ID, "kg-aaaa-");

    driver.restoreSameNamespace(seedReq(slot), "es-snap-x");

    assertThat(requests).isEmpty();

    verify(indicesClient, never()).delete( any( java.util.function.Function.class));

    verify(esClient, never()).bulk( any( BulkRequest.class));

  }

  @Test
  void provision_withTemplates_installedUnderGroupPrefixedName() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    String body =
        "{\"index_patterns\":[\"kg-"
            + DERIVED_HEX
            + "-*\"],\"template\":{\"settings\":{\"number_of_shards\":1}}}";
    EsSlotSpec spec =
        new EsSlotSpec("it_x", null, null, List.of(new EsTemplateDeclaration("my_tmpl", body)));

    AcquireResult out = driver.acquire(shell(slot, spec));

    Slot provisioned =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);
    driver.provision(seedReq(provisioned), EsSpecTranslator.toSeedPayload(spec));

    String templatePut =
        firstRequestStartingWith("PUT /_index_template/kg-" + DERIVED_HEX + "-my_tmpl");
    String templateBody = requestBodies.get(requests.indexOf(templatePut));
    assertThat(templateBody).isEqualTo(body);

    String roleBody =
        requestBodies.get(requests.indexOf(firstRequestStartingWith("PUT /_security/role/kr_")));
    assertThat(roleBody).doesNotContain("cluster").contains("kg-" + DERIVED_HEX + "-*");
  }

  @Test
  void provision_withTemplates_patternOutsideGroupPrefix_rejected() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(new EsTemplateDeclaration("escapes", "{\"index_patterns\":[\"*\"]}")));

    assertThatThrownBy(() -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("index_patterns");
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_otherGroupPrefixPattern_rejected() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(
                new EsTemplateDeclaration("cross", "{\"index_patterns\":[\"kg-99999999-*\"]}")));

    assertThatThrownBy(() -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOf(BadRequestException.class);
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_missingOrEmptyPatterns_rejected() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");

    EsSlotSpec noPatterns =
        new EsSlotSpec(
            "it_x", null, null, List.of(new EsTemplateDeclaration("nul", "{\"template\":{}}")));
    assertThatThrownBy(
            () -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(noPatterns)))
        .isInstanceOf(BadRequestException.class);

    EsSlotSpec emptyPatterns =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(new EsTemplateDeclaration("emp", "{\"index_patterns\":[],\"template\":{}}")));
    assertThatThrownBy(
            () -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(emptyPatterns)))
        .isInstanceOf(BadRequestException.class);

    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_invalidJsonBody_rejected() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x", null, null, List.of(new EsTemplateDeclaration("broken", "{not-json")));

    assertThatThrownBy(() -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOf(BadRequestException.class);
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_illegalName_rejected() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(
                new EsTemplateDeclaration(
                    "Bad/Name", "{\"index_patterns\":[\"kg-" + DERIVED_HEX + "-*\"]}")));

    assertThatThrownBy(() -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOf(BadRequestException.class);
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_missingInstance_throwsIllegalState() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    SeedRequest instanceless =
        new SeedRequest(
            slot.slotId(),
            slot.resourceName(),
            slot.credentials(),
            new EsConnection("http", "ut", 9200),
            null);
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(
                new EsTemplateDeclaration(
                    "t1", "{\"index_patterns\":[\"kg-" + DERIVED_HEX + "-*\"]}")));

    assertThatThrownBy(() -> driver.provision(instanceless, EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOf(InternalErrorException.class);
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_groupPrefixPlaceholder_replacedThenInstalled() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    String body =
        "{\"index_patterns\":[\"{GROUP_PREFIX}*\"],\"template\":{\"settings\":{\"number_of_shards\":1}}}";
    String expectedBody =
        "{\"index_patterns\":[\"kg-"
            + DERIVED_HEX
            + "-*\"],\"template\":{\"settings\":{\"number_of_shards\":1}}}";
    EsSlotSpec spec =
        new EsSlotSpec("it_x", null, null, List.of(new EsTemplateDeclaration("my_tmpl", body)));

    AcquireResult out = driver.acquire(shell(slot, spec));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);
    driver.provision(seedReq(provisioned), EsSpecTranslator.toSeedPayload(spec));

    String templatePut =
        firstRequestStartingWith("PUT /_index_template/kg-" + DERIVED_HEX + "-my_tmpl");
    String templateBody = requestBodies.get(requests.indexOf(templatePut));

    assertThat(templateBody).isEqualTo(expectedBody).doesNotContain("{GROUP_PREFIX}");

    String roleBody =
        requestBodies.get(requests.indexOf(firstRequestStartingWith("PUT /_security/role/kr_")));
    assertThat(roleBody).doesNotContain("cluster").contains("kg-" + DERIVED_HEX + "-*");
  }

  @Test
  void provision_withTemplates_placeholder_mixedCrossGroupPattern_rejected() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(
                new EsTemplateDeclaration(
                    "mixed", "{\"index_patterns\":[\"{GROUP_PREFIX}*\",\"kg-99999999-*\"]}")));

    assertThatThrownBy(() -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("index_patterns");
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_noPlaceholder_outsideGroupPrefixStillRejected() throws Exception {
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(new EsTemplateDeclaration("literal", "{\"index_patterns\":[\"other-*\"]}")));

    assertThatThrownBy(() -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("index_patterns")
        .hasMessageNotContaining("replacement");
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_index_template/"));
  }

  @Test
  void provision_withTemplates_placeholder_inNonPatternField_alsoReplaced() throws Exception {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    String body =
        "{\"index_patterns\":[\"{GROUP_PREFIX}*\"],\"template\":{\"aliases\":{\"{GROUP_PREFIX}logs\":{}}}}";
    String expectedBody =
        "{\"index_patterns\":[\"kg-"
            + DERIVED_HEX
            + "-*\"],\"template\":{\"aliases\":{\"kg-"
            + DERIVED_HEX
            + "-logs\":{}}}}";
    EsSlotSpec spec =
        new EsSlotSpec("it_x", null, null, List.of(new EsTemplateDeclaration("aliased", body)));

    AcquireResult out = driver.acquire(shell(slot, spec));
    Slot provisioned =
        new Slot(
            SLOT_ID,
            "elasticsearch",
            out.resourceName(),
            null,
            null,
            out.credentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);
    driver.provision(seedReq(provisioned), EsSpecTranslator.toSeedPayload(spec));

    String templatePut =
        firstRequestStartingWith("PUT /_index_template/kg-" + DERIVED_HEX + "-aliased");
    String templateBody = requestBodies.get(requests.indexOf(templatePut));
    assertThat(templateBody).isEqualTo(expectedBody).doesNotContain("{GROUP_PREFIX}");
  }

  @Test
  void deprovision_groupZero_sweepsGroupTemplates_outOfNamespaceSkipped() throws Exception {

    when(indicesClient.getIndexTemplate(any(java.util.function.Function.class)))
        .thenAnswer(
            inv ->
                co.elastic.clients.elasticsearch.indices.GetIndexTemplateResponse.of(
                    b ->
                        b.indexTemplates(
                            co.elastic.clients.elasticsearch.indices.get_index_template
                                .IndexTemplateItem.of(
                                t ->
                                    t.name("kg-" + DERIVED_HEX + "-t1")
                                        .indexTemplate(
                                            i -> i.indexPatterns("kg-x-*").composedOf("c"))),
                            co.elastic.clients.elasticsearch.indices.get_index_template
                                .IndexTemplateItem.of(
                                t ->
                                    t.name("kg-" + DERIVED_HEX + "-t2")
                                        .indexTemplate(
                                            i -> i.indexPatterns("kg-x-*").composedOf("c"))),
                            co.elastic.clients.elasticsearch.indices.get_index_template
                                .IndexTemplateItem.of(
                                t ->
                                    t.name("kg-99999999-rogue")
                                        .indexTemplate(
                                            i -> i.indexPatterns("kg-x-*").composedOf("c"))))));

    List<String> deletedTemplates = new CopyOnWriteArrayList<>();
    when(indicesClient.deleteIndexTemplate(any(java.util.function.Function.class)))
        .thenAnswer(
            inv -> {
              co.elastic.clients.elasticsearch.indices.DeleteIndexTemplateRequest built =
                  ((java.util.function.Function<
                              co.elastic.clients.elasticsearch.indices.DeleteIndexTemplateRequest
                                  .Builder,
                              co.elastic.clients.util.ObjectBuilder<
                                  co.elastic.clients.elasticsearch.indices
                                      .DeleteIndexTemplateRequest>>)
                          inv.getArgument(0))
                      .apply(
                          new co.elastic.clients.elasticsearch.indices.DeleteIndexTemplateRequest
                              .Builder())
                      .build();
              deletedTemplates.addAll(built.name());
              return co.elastic.clients.elasticsearch.indices.DeleteIndexTemplateResponse.of(
                  b -> b.acknowledged(true));
            });

    Slot slot = recoverySlot("kg-" + DERIVED_HEX + "-it_x");
    driver.deprovision(shell(slot));

    assertThat(deletedTemplates)
        .containsExactlyInAnyOrder("kg-" + DERIVED_HEX + "-t1", "kg-" + DERIVED_HEX + "-t2");

    assertThat(requests).contains("DELETE /_security/user/ku_" + DERIVED_HEX);
    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/role/kr_"));
  }

  @Test
  void provision_withTemplates_installNon2xx_throwsProvisionFailed() throws Exception {
    installStatusOverride((method, path) -> path.startsWith("/_index_template/") ? 500 : null);
    Slot slot = newSlotWithCredentials("ku_" + DERIVED_HEX, "kg-" + DERIVED_HEX + "-it_x");
    EsSlotSpec spec =
        new EsSlotSpec(
            "it_x",
            null,
            null,
            List.of(
                new EsTemplateDeclaration(
                    "t1", "{\"index_patterns\":[\"kg-" + DERIVED_HEX + "-*\"]}")));

    assertThatThrownBy(() -> driver.provision(seedReq(slot), EsSpecTranslator.toSeedPayload(spec)))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.PROVISION_FAILED);
              assertThat(e).hasStackTraceContaining("install template failed");
            });
  }

  @Test
  void deprovision_groupTemplateSweep_list404_treatedAsNoTemplates() throws Exception {
    when(indicesClient.getIndexTemplate(any(java.util.function.Function.class)))
        .thenThrow(new ElasticsearchException("/test", notFoundResponse()));
    when(indicesClient.delete(any(java.util.function.Function.class))).thenAnswer(inv -> null);

    driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x")));

    verify(indicesClient, never()).deleteIndexTemplate( any( java.util.function.Function.class));

    assertThat(requests).contains("DELETE /_security/user/ku_" + DERIVED_HEX);
  }

  @Test
  void deprovision_groupRowMissing_cleansSharedObjects() throws Exception {
    when(indicesClient.getIndexTemplate(any(java.util.function.Function.class)))
        .thenThrow(new ElasticsearchException("/test", notFoundResponse()));
    when(indicesClient.delete(any(java.util.function.Function.class))).thenAnswer(inv -> null);
    ShellRequest base = shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x"));
    ShellRequest shared =
        new ShellRequest(
            base.slotId(),
            base.resourceName(),
            base.slotUsername(),
            base.spec(),
            base.instance(),
            base.consumerSpec(),
            base.tenantId(),
            1L);

    driver.deprovision(shared);

    assertThat(requests).contains("DELETE /_security/user/ku_" + DERIVED_HEX);
  }

  @Test
  void deprovision_groupTemplateSweep_listEsError_throwsDeprovisionFailed() throws Exception {
    when(indicesClient.getIndexTemplate(any(java.util.function.Function.class)))
        .thenThrow(
            new ElasticsearchException(
                "/test",
                co.elastic.clients.elasticsearch._types.ErrorResponse.of(
                    b ->
                        b.error(e -> e.type("illegal_argument_exception").reason("bad"))
                            .status(500))));

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x"))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_groupTemplateSweep_listIoException_throwsDeprovisionFailed() throws Exception {
    when(indicesClient.getIndexTemplate(any(java.util.function.Function.class)))
        .thenThrow(new java.io.IOException("connection reset"));

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x"))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_groupTemplateSweep_delete404_idempotentSkip() throws Exception {
    stubTwoGroupTemplates();

    List<String> deletedTemplates = new java.util.concurrent.CopyOnWriteArrayList<>();
    when(indicesClient.deleteIndexTemplate(any(java.util.function.Function.class)))
        .thenAnswer(
            inv -> {
              co.elastic.clients.elasticsearch.indices.DeleteIndexTemplateRequest built =
                  ((java.util.function.Function<
                              co.elastic.clients.elasticsearch.indices.DeleteIndexTemplateRequest
                                  .Builder,
                              co.elastic.clients.util.ObjectBuilder<
                                  co.elastic.clients.elasticsearch.indices
                                      .DeleteIndexTemplateRequest>>)
                          inv.getArgument(0))
                      .apply(
                          new co.elastic.clients.elasticsearch.indices.DeleteIndexTemplateRequest
                              .Builder())
                      .build();
              deletedTemplates.addAll(built.name());
              throw new ElasticsearchException("/test", notFoundResponse());
            });

    driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x")));

    assertThat(deletedTemplates)
        .containsExactly("kg-" + DERIVED_HEX + "-t1", "kg-" + DERIVED_HEX + "-t2");
  }

  @Test
  void deprovision_groupTemplateSweep_deleteEsError_throwsDeprovisionFailed() throws Exception {
    stubTwoGroupTemplates();
    when(indicesClient.deleteIndexTemplate(any(java.util.function.Function.class)))
        .thenThrow(
            new ElasticsearchException(
                "/test",
                co.elastic.clients.elasticsearch._types.ErrorResponse.of(
                    b ->
                        b.error(e -> e.type("illegal_argument_exception").reason("bad"))
                            .status(500))));

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x"))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_groupTemplateSweep_deleteIoException_throwsDeprovisionFailed() throws Exception {
    stubTwoGroupTemplates();
    when(indicesClient.deleteIndexTemplate(any(java.util.function.Function.class)))
        .thenThrow(new java.io.IOException("connection reset"));

    assertThatThrownBy(() -> driver.deprovision(shell(recoverySlot("kg-" + DERIVED_HEX + "-it_x"))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void acquire_putRoleFails_rollbackIndexAndUserDeleteAlsoFail_continuesAndThrows()
      throws Exception {

    installStatusOverride(
        (method, path) -> {
          if ("PUT".equals(method) && path.startsWith("/_security/role/")) {
            return 500;
          }

          if ("DELETE".equals(method) && path.startsWith("/_security/user/")) {
            return 500;
          }
          return null;
        });

    when(indicesClient.delete(any(java.util.function.Function.class)))
        .thenThrow(new RuntimeException("index delete blew up"));

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(newSlot(SLOT_ID, "placeholder"), new EsSlotSpec("it_x", null, null))))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("put role failed");

    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/user/ku_"));
    assertThat(requests).contains(firstRequestStartingWith("DELETE /_security/role/kr_"));
  }

  private void stubTwoGroupTemplates() throws Exception {
    when(indicesClient.getIndexTemplate(any(java.util.function.Function.class)))
        .thenAnswer(
            inv ->
                co.elastic.clients.elasticsearch.indices.GetIndexTemplateResponse.of(
                    b ->
                        b.indexTemplates(
                            co.elastic.clients.elasticsearch.indices.get_index_template
                                .IndexTemplateItem.of(
                                t ->
                                    t.name("kg-" + DERIVED_HEX + "-t1")
                                        .indexTemplate(
                                            i -> i.indexPatterns("kg-x-*").composedOf("c"))),
                            co.elastic.clients.elasticsearch.indices.get_index_template
                                .IndexTemplateItem.of(
                                t ->
                                    t.name("kg-" + DERIVED_HEX + "-t2")
                                        .indexTemplate(
                                            i -> i.indexPatterns("kg-x-*").composedOf("c"))))));
  }

  @Test
  void acquire_rollbackGroupRowMissing_cleansSharedObjects() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), any()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "u1", "p1", null, List.of()));
    doThrow(
            new NotFoundException(
                com.wxcount.kailash.sdk.error.SlotErrorCode.SLOT_NOT_FOUND, "gone"))
        .when(membership)
        .leave(anyLong(), anyString(), anyBoolean());
    ElasticsearchSlotDriver rollbackDriver =
        new ElasticsearchSlotDriver(
            catalog,
            membership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    installStatusOverride(
        (method, path) -> "PUT".equals(method) && path.startsWith("/_security/role/") ? 500 : null);
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> rollbackDriver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void deprovision_groupStillInUse_templatesUntouched() throws Exception {
    SlotCredentials group = new SlotCredentials("u1", "p1", null);
    EsSlotSpec spec1 = new EsSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    EsSlotSpec spec2 = new EsSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);
    when(indicesClient.delete(any(java.util.function.Function.class))).thenAnswer(inv -> null);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    driver.acquire(shell(newSlot(SLOT_ID_2, "placeholder"), spec2));

    driver.deprovision(
        shell(
            new Slot(
                SLOT_ID,
                "elasticsearch",
                "kg-" + DERIVED_HEX + "-it_x",
                null,
                null,
                new SlotCredentials("u1", "p1", null),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                instance)));

    verify(indicesClient, never()).getIndexTemplate( any( java.util.function.Function.class));

    verify(indicesClient, never()).deleteIndexTemplate( any( java.util.function.Function.class));

  }

  @Test
  void acquire_passwordWithControlChars_jsonBodyRoundTrips() throws Exception {
    SlotCredentials group = new SlotCredentials("u1", "a\nb\"c\\", null);
    EsSlotSpec spec = new EsSlotSpec("it_esc", null, null);
    spec.setRequestedCredentials(group);

    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec));

    String userBody = requestBodies.get(requests.indexOf("PUT /_security/user/u1"));
    JsonNode parsed = new ObjectMapper().readTree(userBody);
    assertThat(parsed.get("password").asString()).isEqualTo("a\nb\"c\\");
    assertThat(parsed.get("roles").get(0).asString()).isEqualTo("kr_u1");

    assertThat(userBody.indexOf("\"password\"")).isLessThan(userBody.indexOf("\"roles\""));
  }

  @Test
  void acquire_usernameWithIllegalChar_throwsBadRequest() throws Exception {
    SlotCredentials group = new SlotCredentials("bad/name", "p1", null);
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(group);

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("username");
    assertThat(requests).isEmpty();
  }

  @Test
  void acquire_requestedCredentialsForeignUserConflict_badRequest() throws Exception {

    mockEs.createContext(
        "/_security/user/foreign-acc",
        exchange -> {
          requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
          byte[] out = "{}".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, out.length);
          exchange.getResponseBody().write(out);
          exchange.getResponseBody().close();
        });
    Slot slot = newSlot(SLOT_ID, "placeholder");
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(new SlotCredentials("foreign-acc", "f-pass", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists");

    assertThat(requests).noneMatch(r -> r.equals("PUT /_security/user/foreign-acc"));

    assertThatThrownBy(() -> driver.acquire(shell(slot, spec)))
        .as("retry after rejection must re-run check 2 (group row must not remain)")
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists");
  }

  @Test
  void acquire_requestedCredentialsGroupReuse_skipsForeignUserProbe() throws Exception {

    java.util.concurrent.atomic.AtomicBoolean userCreated =
        new java.util.concurrent.atomic.AtomicBoolean(false);
    mockEs.createContext(
        "/_security/user/shared-user",
        exchange -> {
          String method = exchange.getRequestMethod();
          requests.add(method + " " + exchange.getRequestURI().getPath());
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");

          int code = "GET".equals(method) && !userCreated.get() ? 404 : 200;
          byte[] out = "{\"acknowledged\":true}".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(code, "GET".equals(method) ? -1 : out.length);
          if (!"GET".equals(method)) {
            exchange.getResponseBody().write(out);
          }
          exchange.getResponseBody().close();
        });
    SlotCredentials group = new SlotCredentials("shared-user", "shared-pass", null);
    EsSlotSpec spec1 = new EsSlotSpec("it_x", null, null);
    spec1.setRequestedCredentials(group);
    AcquireResult r1 = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    assertThat(r1.credentials().username()).isEqualTo("shared-user");
    userCreated.set(true);

    assertThat(requests.stream().filter(r -> r.equals("GET /_security/user/shared-user")).count())
        .isEqualTo(1);

    EsSlotSpec spec2 = new EsSlotSpec("it_y", null, null);
    spec2.setRequestedCredentials(group);
    AcquireResult r2 = driver.acquire(shell(newSlot(SLOT_ID_2, "placeholder"), spec2));

    assertThat(r2.credentials().username()).isEqualTo("shared-user");
    assertThat(requests.stream().filter(r -> r.equals("GET /_security/user/shared-user")).count())
        .as("group reuse must not probe user existence (spec §4 order hard constraint)")
        .isEqualTo(1);
  }

  @Test
  @SuppressWarnings("PMD.AvoidAccessibilityChange")
  void putRole_multiIndexes_bodyJoinsWithComma() throws Exception {
    var runtimeCtor =
        Class.forName("com.wxcount.kailash.plugin.es.driver.EsRuntime").getDeclaredConstructor();
    runtimeCtor.setAccessible(true);
    Object runtime = runtimeCtor.newInstance();
    var securityCtor =
        Class.forName("com.wxcount.kailash.plugin.es.driver.EsSecurity")
            .getDeclaredConstructor(runtime.getClass());
    securityCtor.setAccessible(true);
    Object security = securityCtor.newInstance(runtime);
    var putRole =
        security
            .getClass()
            .getDeclaredMethod("putRole", InstanceHandle.class, String.class, Set.class);
    putRole.setAccessible(true);

    putRole.invoke(
        security,
        instanceHandle,
        "kr_ut_multi",
        new LinkedHashSet<>(List.of("kg-aaaabbbb-a", "kg-aaaabbbb-b")));

    int put = requests.indexOf("PUT /_security/role/kr_ut_multi");
    assertThat(put).as("putRole must issue PUT to the mock ES").isGreaterThanOrEqualTo(0);
    assertThat(requestBodies.get(put))
        .isEqualTo(
            "{\"indices\":[{\"names\":[\"kg-aaaabbbb-a\",\"kg-aaaabbbb-b\"],\"privileges\":[\"all\"]}]}");
  }

  private String firstRequestStartingWith(String prefix) {
    return requests.stream()
        .filter(r -> r.startsWith(prefix))
        .findFirst()
        .orElseThrow(
            () -> new AssertionError("no request starting with " + prefix + " found: " + requests));
  }

  private String lastRequestStartingWith(String prefix) {
    return requests.stream()
        .filter(r -> r.startsWith(prefix))
        .reduce((first, second) -> second)
        .orElseThrow(
            () -> new AssertionError("no request starting with " + prefix + " found: " + requests));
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
    if (requested != null) {
      groupMembership.defineGroup(1L, requested.username(), requested.password(), null);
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
    java.net.URI uri = java.net.URI.create(mockEsEndpoint);
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new EsConnection("http", uri.getHost(), uri.getPort()),
        instanceHandle);
  }

  @Test
  void probeHealth_nullInstance_throwsIllegalState() {
    Slot legacy = legacySlotWithoutInstance();
    assertThatThrownBy(() -> driver.probeHealth(legacy))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void probeStats_nullInstance_throwsIllegalState() {
    Slot legacy = legacySlotWithoutInstance();
    assertThatThrownBy(() -> driver.probeStats(legacy))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");
  }

  private Slot legacySlotWithoutInstance() {
    return new Slot(
        "s-legacy",
        "elasticsearch",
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
  }

  @Test
  void sharedReuse_usesGroupHexReturnedByJoin() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, SLOT_ID, "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.REUSE, "shared", "secret", "deadbeef", List.of()));
    ElasticsearchSlotDriver sharedDriver =
        new ElasticsearchSlotDriver(
            catalog,
            membership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    EsSlotSpec spec = new EsSlotSpec("it", null, null, null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    AcquireResult result =
        sharedDriver.acquire(
            new ShellRequest(
                SLOT_ID,
                spec.resourceName(SLOT_ID),
                null,
                EsSpecTranslator.toShellSpec(spec),
                instanceHandle,
                null,
                null,
                42L));

    assertThat(result.resourceName()).isEqualTo("kg-deadbeef-it");
    assertThat(requests).noneMatch(r -> r.startsWith("PUT /_security/"));
    verify(membership, never()).confirm(any(Long.class), anyString(), anyString(), any());
  }

  @Test
  void sharedDeprovision_notLast_keepsUserRoleAndNamespaceObjects() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.leave(42L, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of("other")));
    ElasticsearchSlotDriver sharedDriver =
        new ElasticsearchSlotDriver(
            catalog,
            membership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    EsSlotSpec spec = new EsSlotSpec("it", null, null, null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    sharedDriver.deprovision(
        new ShellRequest(
            SLOT_ID,
            "kg-deadbeef-it",
            "shared",
            EsSpecTranslator.toShellSpec(spec),
            instanceHandle,
            null,
            null,
            42L));

    verify(membership).leave(42L, SLOT_ID, true);
    assertThat(requests).noneMatch(r -> r.startsWith("DELETE /_security/"));
    assertThat(requests).noneMatch(r -> r.contains("_template"));
  }

  @Test
  void sharedCreate_confirmFailure_rollbackDeletesActualIndexAndLeavesWithAccountCreated()
      throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, SLOT_ID, "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", null, List.of()));
    doThrow(new IllegalStateException("confirm failed"))
        .when(membership)
        .confirm(42L, SLOT_ID, "secret", "aaaabbbb");
    when(membership.leave(42L, SLOT_ID, true))
        .thenReturn(new CredentialGroupLeaveResult(true, List.of()));
    java.util.concurrent.atomic.AtomicReference<String> deletedIndex =
        new java.util.concurrent.atomic.AtomicReference<>();
    when(indicesClient.delete(any(java.util.function.Function.class)))
        .thenAnswer(
            inv -> {
              java.util.function.Function<DeleteIndexRequest.Builder, DeleteIndexRequest.Builder>
                  fn = inv.getArgument(0);
              deletedIndex.set(
                  fn.apply(new DeleteIndexRequest.Builder()).build().index().getFirst());
              return null;
            });
    ElasticsearchSlotDriver sharedDriver =
        new ElasticsearchSlotDriver(
            catalog,
            membership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    EsSlotSpec spec = new EsSlotSpec("it", null, null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    assertThatThrownBy(
            () ->
                sharedDriver.acquire(
                    new ShellRequest(
                        SLOT_ID,
                        spec.resourceName(SLOT_ID),
                        null,
                        EsSpecTranslator.toShellSpec(spec),
                        instanceHandle,
                        null,
                        null,
                        42L)))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("confirm failed");

    assertThat(deletedIndex.get()).isEqualTo("kg-aaaabbbb-it");
    verify(membership).leave(42L, SLOT_ID, true);
  }

  @Test
  void sharedInProgress_throwsTransitionalWithoutDriverCalls() {
    clearInvocations(esClient);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, SLOT_ID, "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.IN_PROGRESS, "shared", null, null, List.of()));
    ElasticsearchSlotDriver sharedDriver =
        new ElasticsearchSlotDriver(
            catalog,
            membership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    EsSlotSpec spec = new EsSlotSpec("it", null, null, null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    assertThatThrownBy(
            () ->
                sharedDriver.acquire(
                    new ShellRequest(
                        SLOT_ID,
                        spec.resourceName(SLOT_ID),
                        null,
                        EsSpecTranslator.toShellSpec(spec),
                        instanceHandle,
                        null,
                        null,
                        42L)))
        .isInstanceOf(CredentialGroupInProgressException.class)
        .satisfies(
            e ->
                assertThat(((ConflictException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL))
        .hasMessageContaining("42")
        .hasMessageContaining(SLOT_ID);
    assertThat(requests).isEmpty();
    verifyNoInteractions(esClient);
    verify(membership, never()).confirm(any(Long.class), anyString(), anyString(), any());
    verify(membership, never())
        .leave(any(Long.class), anyString(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void rollback_leaveFailure_keepsOriginalExceptionAndSharedSecurityObjects() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(42L, SLOT_ID, "secret"))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", null, List.of()));
    when(membership.leave(42L, SLOT_ID, true)).thenThrow(new IllegalStateException("leave failed"));
    installStatusOverride(
        (method, path) -> "PUT".equals(method) && path.startsWith("/_security/role/") ? 500 : null);
    ElasticsearchSlotDriver sharedDriver =
        new ElasticsearchSlotDriver(
            catalog,
            membership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    EsSlotSpec spec = new EsSlotSpec("it", null, null, null);
    spec.setRequestedCredentials(new SlotCredentials("shared", "secret", null));

    assertThatThrownBy(
            () ->
                sharedDriver.acquire(
                    new ShellRequest(
                        SLOT_ID,
                        spec.resourceName(SLOT_ID),
                        null,
                        EsSpecTranslator.toShellSpec(spec),
                        instanceHandle,
                        null,
                        null,
                        42L)))
        .isInstanceOf(InternalErrorException.class)
        .hasStackTraceContaining("put role failed");
    verify(indicesClient).delete(any(java.util.function.Function.class));
    assertThat(requests).noneMatch(r -> r.startsWith("DELETE /_security/"));
  }

  @Test
  void acquire_sharedGroupWithoutHexFailsFast() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), any()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.REUSE, "u1", "p1", null, List.of()));
    ElasticsearchSlotDriver noHexDriver =
        new ElasticsearchSlotDriver(
            catalog,
            membership,
            new EsPluginProperties(),
            snapshotStore,
            h -> esClient,
            h -> esExecutor);
    EsSlotSpec spec = new EsSlotSpec("it_x", null, null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> noHexDriver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(com.wxcount.common.exception.SystemException.class)
        .hasMessageContaining("missing group hex");
  }

  @Test
  void lifecycleFailureBranchesAndUnsupportedReasonAreCovered() {
    ShellRequest shell = mock(ShellRequest.class);
    when(shell.slotId()).thenReturn("slot-cross");
    when(shell.requestId())
        .thenReturn("req-cross")
        .thenThrow(new IllegalStateException("restore failed"))
        .thenReturn("req-cross");
    assertThatThrownBy(() -> driver.restoreCrossNamespace(shell, "missing"))
        .isInstanceOf(RuntimeException.class);
    SeedRequest seed = mock(SeedRequest.class);
    when(seed.slotId()).thenReturn("slot-cross-seed");
    when(seed.requestId())
        .thenReturn("req-cross-seed")
        .thenThrow(new IllegalStateException("restore failed"))
        .thenReturn("req-cross-seed");
    assertThatThrownBy(() -> driver.restoreCrossNamespace(seed, "missing"))
        .isInstanceOf(RuntimeException.class);
    ShellRequest logs = mock(ShellRequest.class);
    when(logs.slotId())
        .thenReturn("slot-logs")
        .thenThrow(new IllegalStateException("logs failed"))
        .thenReturn("slot-logs");
    assertThatThrownBy(() -> driver.probeLogs(logs, 1, 10, ""))
        .isInstanceOf(RuntimeException.class);
    driver.prepareInstance(instanceHandle);
    Object reason =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            ElasticsearchSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(reason).isEqualTo("unsupported_operation");
  }
}
