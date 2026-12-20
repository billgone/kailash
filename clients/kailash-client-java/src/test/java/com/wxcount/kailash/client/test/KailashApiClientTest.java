/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.SystemException;
import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashApiClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.exc.InvalidTypeIdException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("KailashApiClient")
class KailashApiClientTest {

  private static final String SLOT_JSON =
      "{\"slotId\":\"kg_ab12cd34\",\"category\":\"client-test\",\"resourceName\":\"kg_ab12cd34_demo\","
          + "\"connection\":{\"category\":\"client-test\",\"scheme\":\"http\",\"host\":\"10.0.0.5\","
          + "\"port\":9200},"
          + "\"urls\":{\"http\":\"http://10.0.0.5:9200\"},"
          + "\"status\":\"PROVISIONED\"}";

  private static HttpServer server;

  private static String baseUrl;

  private static final AtomicReference<String> recordedContentLength = new AtomicReference<>();

  private static final AtomicReference<String> recordedTransferEncoding = new AtomicReference<>();

  private static final AtomicInteger recordedBodyBytes = new AtomicInteger(-1);

  @BeforeAll
  static void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/slots",
        exchange -> {
          recordedContentLength.set(exchange.getRequestHeaders().getFirst("Content-Length"));
          recordedTransferEncoding.set(exchange.getRequestHeaders().getFirst("Transfer-Encoding"));
          recordedBodyBytes.set(exchange.getRequestBody().readAllBytes().length);
          byte[] bytes = SLOT_JSON.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (var out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    server.start();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterAll
  static void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  @DisplayName("默认 builder（KailashApiClient）反序列化含 connection 的 Slot 成功——文档链路不炸")
  void defaultBuilder_deserializesConnection() throws Exception {
    ApiClient apiClient =
        KailashApiClient.builder().baseUrl(baseUrl).basicAuth("user", "password").build();

    Slot slot =
        new SlotControllerApi(apiClient)
            .acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test")));

    assertThat(slot.slotId()).isEqualTo("kg_ab12cd34");
    assertThat(slot.connection()).isNotNull();
    assertThat(slot.connection().category()).isEqualTo("client-test");
    assertThat(slot.connection().host()).isEqualTo("10.0.0.5");
    assertThat(slot.connection().port()).isEqualTo(9200);
    assertThat(slot.urls()).containsEntry("http", "http://10.0.0.5:9200");
    apiClient.close();
  }

  @Test
  @DisplayName("反向钉：裸 ApiClient.builder()（无 kailash serializer）仍硬抛——工厂存在的理由")
  void bareApiClientBuilder_stillThrows_whyTheFactoryExists() {

    ApiClient apiClient =
        ApiClient.builder().baseUrl(baseUrl).basicAuth("user", "password").build();

    assertThatThrownBy(
            () ->
                new SlotControllerApi(apiClient)
                    .acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test"))))
        .isInstanceOf(SystemException.class)
        .hasRootCauseInstanceOf(InvalidTypeIdException.class);
  }

  @Test
  @DisplayName("acquire 请求带 Content-Length 且无 Transfer-Encoding（非 chunked，服务端拒绝 chunked 请求体，回 411）")
  void acquireRequestCarriesContentLength() throws Exception {
    recordedContentLength.set(null);
    recordedTransferEncoding.set(null);
    recordedBodyBytes.set(-1);

    ApiClient apiClient =
        KailashApiClient.builder().baseUrl(baseUrl).basicAuth("user", "password").build();

    new SlotControllerApi(apiClient)
        .acquire(new AcquireRequest(ClientTestSlotSpec.of("client-test")));

    assertThat(recordedTransferEncoding.get())
        .as("acquire 请求不得是 chunked（服务端拒绝 chunked 请求体，回 411）")
        .isNull();
    assertThat(recordedContentLength.get())
        .as("Content-Length 头应等于服务端实收请求体字节数")
        .isNotNull()
        .isEqualTo(String.valueOf(recordedBodyBytes.get()));
    apiClient.close();
  }
}
