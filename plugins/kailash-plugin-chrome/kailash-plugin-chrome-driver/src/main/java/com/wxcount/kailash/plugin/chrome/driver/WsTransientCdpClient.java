/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
final class WsTransientCdpClient implements TransientCdpClient {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

  private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(10);

  private final HttpClient httpClient;
  private final WebSocket webSocket;
  private final ConcurrentMap<Long, CompletableFuture<JsonNode>> pending;
  private final Duration connectTimeout;
  private final Duration responseTimeout;
  private final AtomicLong nextId = new AtomicLong();

  private WsTransientCdpClient(
      HttpClient httpClient,
      WebSocket webSocket,
      ConcurrentMap<Long, CompletableFuture<JsonNode>> pending,
      Duration connectTimeout,
      Duration responseTimeout) {
    this.httpClient = httpClient;
    this.webSocket = webSocket;
    this.pending = pending;
    this.connectTimeout = connectTimeout;
    this.responseTimeout = responseTimeout;
  }

  public static TransientCdpClient open(String chromeHttpBase) {
    return open(chromeHttpBase, CONNECT_TIMEOUT, RESPONSE_TIMEOUT);
  }

  public static TransientCdpClient open(
      String chromeHttpBase, Duration connectTimeout, Duration responseTimeout) {
    HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    try {
      String wsUrl = fetchWebSocketDebuggerUrl(httpClient, chromeHttpBase, connectTimeout);
      ConcurrentMap<Long, CompletableFuture<JsonNode>> responses = new ConcurrentHashMap<>();
      WebSocket webSocket =
          httpClient
              .newWebSocketBuilder()
              .buildAsync(URI.create(wsUrl), new TransientWire(responses))
              .get(connectTimeout.toMillis(), TimeUnit.MILLISECONDS);
      return new WsTransientCdpClient(
          httpClient, webSocket, responses, connectTimeout, responseTimeout);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      httpClient.close();
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "interrupted while opening transient CDP connection to " + chromeHttpBase,
          e);
    } catch (Exception e) {
      httpClient.close();
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "failed to open transient CDP connection to " + chromeHttpBase + ": " + e,
          e);
    }
  }

  @Override
  public <T> T send(String method, Object params, Class<T> resultType) {
    long id = nextId.incrementAndGet();
    CompletableFuture<JsonNode> response = new CompletableFuture<>();
    pending.put(id, response);
    ObjectNode frame = MAPPER.createObjectNode();
    frame.put("id", id);
    frame.put("method", method);
    if (params != null) {
      frame.set("params", MAPPER.valueToTree(params));
    }
    try {
      webSocket
          .sendText(MAPPER.writeValueAsString(frame), true)
          .get(responseTimeout.toMillis(), TimeUnit.MILLISECONDS);
      JsonNode reply = response.get(responseTimeout.toMillis(), TimeUnit.MILLISECONDS);
      JsonNode error = reply.get("error");
      if (error != null) {
        throw new CdpCommandException(method, error.path("message").asText(error.toString()));
      }
      return MAPPER.treeToValue(reply.path("result"), resultType);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause() == null ? e : e.getCause();

      if (cause instanceof RuntimeException runtime) {
        throw runtime;
      }
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "CDP command " + method + " failed: " + cause, cause);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "interrupted while awaiting CDP response for " + method,
          e);
    } catch (TimeoutException e) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "timed out awaiting CDP response for " + method, e);
    } finally {
      pending.remove(id);
    }
  }

  @Override
  public void close() {
    try {
      webSocket
          .sendClose(WebSocket.NORMAL_CLOSURE, "transient cdp client done")
          .get(connectTimeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[transient-cdp] close handshake failed (connection already terminal?): {}",
            e.toString());
      }
    } finally {
      httpClient.close();
    }
  }

  static HttpResponse<String> fetchVersionResponse(
      HttpClient httpClient, String chromeHttpBase, Duration timeout)
      throws IOException, InterruptedException {
    String url =
        chromeHttpBase.endsWith("/")
            ? chromeHttpBase + "json/version"
            : chromeHttpBase + "/json/version";
    return httpClient.send(
        HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private static String fetchWebSocketDebuggerUrl(
      HttpClient httpClient, String chromeHttpBase, Duration timeout)
      throws IOException, InterruptedException {
    HttpResponse<String> response = fetchVersionResponse(httpClient, chromeHttpBase, timeout);
    if (response.statusCode() != 200) {
      throw new InternalErrorException(
          SystemErrorCode.IO_ERROR,
          "/json/version HTTP " + response.statusCode() + ": " + response.body());
    }
    String wsUrl = MAPPER.readTree(response.body()).path("webSocketDebuggerUrl").asText(null);
    if (wsUrl == null || wsUrl.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.IO_ERROR,
          "/json/version response carries no webSocketDebuggerUrl: " + response.body());
    }
    return wsUrl;
  }

  private static final class TransientWire implements WebSocket.Listener {

    private final ConcurrentMap<Long, CompletableFuture<JsonNode>> responses;

    @SuppressWarnings("PMD.AvoidStringBufferField")
    private final StringBuilder frame = new StringBuilder();

    TransientWire(ConcurrentMap<Long, CompletableFuture<JsonNode>> responses) {
      this.responses = responses;
    }

    @Override
    public void onOpen(WebSocket webSocket) {
      webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      frame.append(data);
      if (last) {
        String text = frame.toString();
        frame.setLength(0);
        JsonNode reply = MAPPER.readTree(text);
        long id = reply.path("id").asLong();
        CompletableFuture<JsonNode> future = responses.remove(id);
        if (future != null) {
          future.complete(reply);
        }
      }
      webSocket.request(1);
      return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
      failPending(
          new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "CDP connection closed by peer: "
                  + statusCode
                  + (reason.isEmpty() ? "" : " " + reason)));
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      failPending(
          error instanceof RuntimeException runtime
              ? runtime
              : new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, error));
    }

    private void failPending(Throwable error) {
      responses.values().forEach(future -> future.completeExceptionally(error));
      responses.clear();
    }
  }
}
