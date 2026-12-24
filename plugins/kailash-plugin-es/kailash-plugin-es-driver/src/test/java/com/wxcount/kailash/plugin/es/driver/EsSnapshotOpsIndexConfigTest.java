/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsSnapshotOpsIndexConfigTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  private static final String INDEX_NAME = "kg-aaaabbbb-it_x";

  private HttpServer stub;

  @AfterEach
  void stopStub() {
    if (stub != null) {
      stub.stop(0);
    }
  }

  @Test
  @DisplayName("剥五项：settings.index 带五项只删五项，其余 settings/mappings 全保留")
  void strip_removesOnlyFiveGeneratedKeys() {
    JsonNode config =
        JSON.readTree(
            "{\"aliases\":{\"keep-me\":{}},"
                + "\"mappings\":{\"properties\":{\"content\":{\"type\":\"keyword\"}}},"
                + "\"settings\":{\"index\":{"
                + "\"uuid\":\"u1\",\"creation_date\":\"1700000000000\","
                + "\"provided_name\":\""
                + INDEX_NAME
                + "\",\"version\":{\"created\":\"9400299\"},"
                + "\"history\":{\"minimum_compat\":\"8000099\"},"
                + "\"number_of_shards\":\"2\",\"number_of_replicas\":\"0\"}}}");

    JsonNode stripped = EsSnapshotOps.stripEsGeneratedIndexSettings(config);

    assertThat(stripped.path("settings").path("index").path("uuid").isMissingNode()).isTrue();
    assertThat(stripped.path("settings").path("index").has("creation_date")).isFalse();
    assertThat(stripped.path("settings").path("index").has("provided_name")).isFalse();
    assertThat(stripped.path("settings").path("index").has("version")).isFalse();
    assertThat(stripped.path("settings").path("index").has("history")).isFalse();

    assertThat(stripped.path("settings").path("index").path("number_of_shards").asString())
        .isEqualTo("2");
    assertThat(stripped.path("settings").path("index").path("number_of_replicas").asString())
        .isEqualTo("0");
    assertThat(stripped.path("mappings").path("properties").path("content").path("type").asString())
        .isEqualTo("keyword");
    assertThat(stripped.path("aliases")).isNotEmpty();

    assertThat(config.path("settings").path("index").path("uuid").asString()).isEqualTo("u1");
  }

  @Test
  @DisplayName("快路径：无 settings 键 → 原对象原样返回（零拷贝）")
  void strip_noSettings_returnsSameInstance() {
    JsonNode config = JSON.readTree("{\"mappings\":{\"properties\":{}}}");

    assertThat(EsSnapshotOps.stripEsGeneratedIndexSettings(config)).isSameAs(config);
  }

  @Test
  @DisplayName("快路径：空 settings（或无 index 段）→ 原对象原样返回（零拷贝）")
  void strip_emptySettingsOrNoIndexSection_returnsSameInstance() {
    JsonNode emptySettings = JSON.readTree("{\"settings\":{},\"mappings\":{}}");
    assertThat(EsSnapshotOps.stripEsGeneratedIndexSettings(emptySettings)).isSameAs(emptySettings);

    JsonNode noIndexSection =
        JSON.readTree("{\"settings\":{\"number_of_shards\":\"2\"},\"mappings\":{}}");
    assertThat(EsSnapshotOps.stripEsGeneratedIndexSettings(noIndexSection))
        .isSameAs(noIndexSection);
  }

  @Test
  @DisplayName("五项一项都不在（手工 payload 形态）→ 原对象原样返回（零拷贝）")
  void strip_nonePresent_returnsSameInstance() {
    JsonNode config =
        JSON.readTree("{\"settings\":{\"index\":{\"number_of_shards\":\"1\"}},\"mappings\":{}}");

    assertThat(EsSnapshotOps.stripEsGeneratedIndexSettings(config)).isSameAs(config);
  }

  @Test
  @DisplayName("null（空快照/未抓到结构形态）→ 原样返回 null")
  void strip_null_returnsNull() {
    assertThat(EsSnapshotOps.stripEsGeneratedIndexSettings(null)).isNull();
  }

  @Test
  @DisplayName("404（索引不存在）→ 返 null（未物化 slot = 空快照语义）")
  void capture_404_returnsNull() throws Exception {
    startStub(respondWith(404, ""));

    assertThat(captureOnStub()).isNull();
  }

  @Test
  @DisplayName("403（无权限）→ 抛 SNAPSHOT_FAILED，消息含状态码与 ES 响应体")
  void capture_403_throwsSnapshotFailed() throws Exception {
    startStub(respondWith(403, "{\"error\":{\"reason\":\"forbidden by ut\"}}"));

    assertThatThrownBy(() -> captureOnStub())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("403")
        .hasMessageContaining(INDEX_NAME)
        .hasMessageContaining("forbidden by ut")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  @DisplayName("500（服务端错）→ 抛 SNAPSHOT_FAILED，消息含状态码与 ES 响应体")
  void capture_500_throwsSnapshotFailed() throws Exception {
    startStub(respondWith(500, "{\"error\":{\"reason\":\"es is broken\"}}"));

    assertThatThrownBy(() -> captureOnStub())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("500")
        .hasMessageContaining("es is broken");
    assertThatThrownBy(() -> captureOnStub())
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  @DisplayName("200 → 返回内层 indexConfig（外层键 = index 名）")
  void capture_200_returnsInnerConfig() throws Exception {
    String inner =
        "{\"mappings\":{\"properties\":{\"content\":{\"type\":\"keyword\"}}},"
            + "\"settings\":{\"index\":{\"uuid\":\"u1\",\"number_of_shards\":\"1\"}}}";
    startStub(respondWith(200, "{\"" + INDEX_NAME + "\":" + inner + "}"));

    JsonNode captured = captureOnStub();

    assertThat(captured).isNotNull();
    assertThat(captured.path("mappings").path("properties").path("content").path("type").asString())
        .isEqualTo("keyword");

    assertThat(captured.path("settings").path("index").path("uuid").asString()).isEqualTo("u1");
  }

  @Test
  @DisplayName("传输层连不上 → 抛 SNAPSHOT_FAILED（transport 原因，不静默裸建）")
  void capture_transportFailure_throwsSnapshotFailed() {

    ShellRequest req = shellRequestOn("http://127.0.0.1:1");

    assertThatThrownBy(() -> EsSnapshotOps.captureIndexConfigRaw(req, INDEX_NAME))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("transport");
    assertThatThrownBy(() -> EsSnapshotOps.captureIndexConfigRaw(req, INDEX_NAME))
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  @DisplayName("200 但响应体非 JSON → 抛 SNAPSHOT_FAILED（中间层异常形态，fail-fast 不猜）")
  void capture_200_nonJsonBody_throwsSnapshotFailed() throws Exception {
    startStub(respondWith(200, "<<not-json>>"));

    assertThatThrownBy(() -> captureOnStub())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("not valid JSON")
        .hasMessageContaining(INDEX_NAME)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  @DisplayName("200 但外层键不是 index 名 → 抛 SNAPSHOT_FAILED（ES 契约异常形态，fail-fast 不猜）")
  void capture_200_missingOuterKey_throwsSnapshotFailed() throws Exception {
    startStub(respondWith(200, "{\"someone-else-index\":{}}"));

    assertThatThrownBy(() -> captureOnStub())
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("missing index key")
        .hasMessageContaining(INDEX_NAME)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);
  }

  @Test
  @DisplayName("ensureIndex：exists=false 后 PUT 非 2xx → 抛 PROVISION_FAILED（消息含状态码/索引名/ES 响应体）")
  void ensureIndex_putNon2xx_throwsProvisionFailed() throws Exception {
    startStub(respondWith(400, "{\"error\":{\"reason\":\"unknown setting [index.uuid]\"}}"));
    co.elastic.clients.elasticsearch.ElasticsearchClient esClient =
        org.mockito.Mockito.mock(co.elastic.clients.elasticsearch.ElasticsearchClient.class);
    co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient indicesClient =
        org.mockito.Mockito.mock(
            co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient.class);
    org.mockito.Mockito.when(esClient.indices()).thenReturn(indicesClient);
    org.mockito.Mockito.when(
            indicesClient.exists(
                org.mockito.ArgumentMatchers.any(java.util.function.Function.class)))
        .thenReturn(new co.elastic.clients.transport.endpoints.BooleanResponse(false));
    com.wxcount.kailash.plugin.es.EsConnection connection =
        new com.wxcount.kailash.plugin.es.EsConnection(
            "http", "127.0.0.1", stub.getAddress().getPort());
    com.wxcount.kailash.sdk.dto.SeedRequest req =
        new com.wxcount.kailash.sdk.dto.SeedRequest(
            "slot-ut",
            INDEX_NAME,
            new SlotCredentials("ku_aaaabbbb", "pw", null),
            connection,
            null);

    assertThatThrownBy(
            () ->
                EsIndices.ensureIndex(
                    INDEX_NAME, JSON.readTree("{\"mappings\":{},\"settings\":{}}"), esClient, req))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("create index failed")
        .hasMessageContaining("400")
        .hasMessageContaining(INDEX_NAME)
        .hasMessageContaining("unknown setting")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.PROVISION_FAILED);
  }

  private void startStub(java.util.function.BiConsumer<HttpExchange, OutputStream> responder)
      throws Exception {
    stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    stub.createContext(
        "/",
        exchange -> {
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          responder.accept(exchange, exchange.getResponseBody());
          exchange.close();
        });
    stub.start();
  }

  private static java.util.function.BiConsumer<HttpExchange, OutputStream> respondWith(
      int status, String body) {
    return (exchange, out) -> {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      try {
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
          out.write(bytes);
        }
      } catch (java.io.IOException e) {
        throw new IllegalStateException("stub respond failed", e);
      }
    };
  }

  private JsonNode captureOnStub() {
    return EsSnapshotOps.captureIndexConfigRaw(
        shellRequestOn("http://127.0.0.1:" + stub.getAddress().getPort()), INDEX_NAME);
  }

  private static ShellRequest shellRequestOn(String endpoint) {
    return new ShellRequest(
        "slot-ut",
        INDEX_NAME,
        "ku_aaaabbbb",
        new ShellSpec(null, null, null, null, null, null),
        new InstanceHandle(
            "ut-es",
            "elasticsearch",
            null,
            endpoint,
            null,
            new SlotCredentials("elastic", "pw", null),
            null));
  }
}
