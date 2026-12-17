/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
class UpstreamWire implements WebSocket.Listener {

  final HttpClient client;
  final UpstreamConnection.Listener listener;
  private final FrameAssembler assembler;
  final IdMap idMap = new IdMap();

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile boolean closeInitiated;

  UpstreamWire(HttpClient client, UpstreamConnection.Listener listener, long maxFrameBytes) {
    this.client = client;
    this.listener = listener;
    this.assembler = new FrameAssembler(maxFrameBytes);
  }

  @Override
  public void onOpen(WebSocket webSocket) {
    webSocket.request(1);
  }

  @Override
  public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
    if (closeInitiated) {
      webSocket.request(1);
      return null;
    }
    assembler.feed(data, last);
    if (assembler.isOverflow()) {
      log.warn("[cdp-upstream] frame exceeds size limit, closing 1009");
      return initiateClose(webSocket, 1009, "frame too large");
    }
    if (last) {
      JsonNode frame;
      try {
        frame = assembler.complete();
      } catch (JacksonException e) {
        log.warn("[cdp-upstream] malformed JSON frame, closing 1007: {}", e.getMessage());
        return initiateClose(webSocket, 1007, "invalid JSON frame");
      }
      dispatch(frame);
    }
    webSocket.request(1);
    return null;
  }

  @Override
  public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
    log.warn("[cdp-upstream] binary frame received (CDP is text-only), closing 1003");
    return initiateClose(webSocket, 1003, "binary frames not supported");
  }

  @Override
  public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
    try {
      listener.onClosed(statusCode, reason);
    } finally {
      client.close();
    }
    return null;
  }

  @Override
  public void onError(WebSocket webSocket, Throwable error) {
    log.warn("[cdp-upstream] upstream terminated abnormally: {}", error);
    try {
      listener.onClosed(1006, error.toString());
    } finally {
      client.close();
    }
  }

  CompletionStage<?> initiateClose(WebSocket webSocket, int code, String reason) {
    if (!closeInitiated) {
      closeInitiated = true;
      int sendable = UpstreamConnection.sendableCloseCode(code);
      if (sendable != code && log.isDebugEnabled()) {
        log.debug(
            "[cdp-upstream] close code {} normalized to {} (JDK sendClose restriction)",
            code,
            sendable);
      }
      webSocket
          .sendClose(sendable, reason)
          .whenComplete(
              (socket, error) -> {
                if (error != null) {
                  log.warn("[cdp-upstream] close send failed: code={}, {}", sendable, error);
                }
              });
    }
    webSocket.request(1);
    return null;
  }

  void dispatch(JsonNode frame) {
    if (!frame.has("id")) {
      listener.onFrame(frame, null);
      return;
    }
    long id = frame.path("id").asLong();
    if (id >= IdMap.OWN_ID_BASE) {
      if (idMap.takeOwn(id)) {
        listener.onOwnResponse(id, frame);
      } else {
        log.warn("[cdp-upstream] unknown own response id={} dropped", id);
      }
      return;
    }
    IdMap.PendingCommand pending = idMap.takeCommand(id);
    if (pending == null) {
      log.warn("[cdp-upstream] upstream response id={} has no mapping, dropped", id);
      return;
    }
    ((ObjectNode) frame).put("id", pending.downstreamId());
    listener.onFrame(frame, pending.method());
  }
}
