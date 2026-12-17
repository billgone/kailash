/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletableFuture;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
public final class UpstreamConnection {

  private final WebSocket webSocket;
  private final UpstreamWire wire;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);

  UpstreamConnection(WebSocket webSocket, UpstreamWire wire) {
    this.webSocket = webSocket;
    this.wire = wire;
  }

  @SuppressWarnings("PMD.CloseResource")
  public static CompletableFuture<UpstreamConnection> open(
      URI wsUri, Listener listener, long maxFrameBytes) {
    HttpClient client = HttpClient.newHttpClient();
    UpstreamWire wire = new UpstreamWire(client, listener, maxFrameBytes);
    return client
        .newWebSocketBuilder()
        .buildAsync(wsUri, wire)
        .thenApply(
            webSocket -> {
              log.info("[cdp-upstream] upstream connected: {}", wsUri);
              return new UpstreamConnection(webSocket, wire);
            })
        .whenComplete(
            (connection, error) -> {
              if (error != null) {
                client.close();
              }
            });
  }

  public long sendCommand(long downstreamId, JsonNode frame) {
    if (!(frame instanceof ObjectNode command)) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "CDP command frame must be a JSON object: " + frame);
    }
    long upstreamId =
        wire.idMap.registerCommand(downstreamId, command.path("method").asString(null));
    ObjectNode outbound = command.deepCopy();
    outbound.put("id", upstreamId);
    send(
        Json.MAPPER.writeValueAsString(outbound),
        "command downstreamId=" + downstreamId + ", upstreamId=" + upstreamId);
    return upstreamId;
  }

  public long sendOwn(String method, JsonNode params) {
    long ownId = wire.idMap.registerOwn();
    ObjectNode outbound = Json.MAPPER.createObjectNode();
    outbound.put("id", ownId);
    outbound.put("method", method);
    if (params != null && !params.isMissingNode()) {
      outbound.set("params", params);
    }
    send(Json.MAPPER.writeValueAsString(outbound), "own method=" + method + ", id=" + ownId);
    return ownId;
  }

  public void close(int code, String reason) {
    wire.initiateClose(webSocket, code, reason);
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  private void send(String json, String context) {
    CompletableFuture<WebSocket> appended;
    synchronized (this) {
      appended = sendChain.thenComposeAsync(ignored -> webSocket.sendText(json, true));
      sendChain = appended;
    }
    appended.whenComplete(
        (socket, error) -> {
          if (error != null) {
            log.warn("[cdp-upstream] upstream send failed ({}): {}", context, error);
          }
        });
  }

  @SuppressWarnings("PMD.UseUnderscoresInNumericLiterals")
  static int sendableCloseCode(int code) {
    if (code < 1000 || code > 4999 || (code >= 1016 && code <= 2999)) {
      return 1011;
    }
    return switch (code) {
      case 1002, 1003, 1004, 1005, 1006, 1007, 1009, 1010, 1012, 1013, 1014, 1015 -> 1011;
      default -> code;
    };
  }

  public interface Listener {

    void onFrame(JsonNode frame, String methodOfPendingCommand);

    void onOwnResponse(long ownId, JsonNode result);

    void onClosed(int code, String reason);
  }
}
