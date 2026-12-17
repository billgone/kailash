/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
public final class RelayConnection implements UpstreamConnection.Listener, ManagedConnection {

  private static final String METHOD_SET_AUTO_ATTACH = "Target.setAutoAttach";

  private final WebSocketSession downstream;
  private final CdpRelayHooks hooks;
  private final RewritePipeline pipeline;
  private final String slotId;
  private final String contextId;
  private final Set<String> allowedTargetIds = ConcurrentHashMap.newKeySet();
  private final Set<String> allowedSessionIds = ConcurrentHashMap.newKeySet();
  private final ConnStateImpl connState = new ConnStateImpl();

  private final Queue<JsonNode> pendingUpstream = new ArrayDeque<>();

  private final Object upstreamLock = new Object();
  private final Object sendLock = new Object();
  private final AtomicBoolean closed = new AtomicBoolean();

  private final ConcurrentMap<Long, String> ownMethods = new ConcurrentHashMap<>();

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile UpstreamConnection upstream;

  public RelayConnection(
      WebSocketSession downstream, CdpRelayHooks hooks, String slotId, String contextId) {
    this.downstream = downstream;
    this.hooks = hooks;
    this.pipeline = new RewritePipeline(hooks);
    this.slotId = slotId;
    this.contextId = contextId;
    hooks.onConnect(connState);
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void upstreamReady(UpstreamConnection upstream) {
    synchronized (upstreamLock) {
      if (closed.get()) {
        upstream.close(1000, "bridge closed before upstream ready");
        return;
      }
      this.upstream = upstream;
      sendOwn(METHOD_SET_AUTO_ATTACH, autoAttachParams());
      while (!pendingUpstream.isEmpty()) {
        JsonNode frame = pendingUpstream.poll();
        upstream.sendCommand(frame.path("id").asLong(), frame);
      }
      log.info("[cdp-relay] upstream ready, auto-attach sent: slotId={}", slotId);
    }
  }

  public void onDownstreamText(String text) {
    JsonNode parsed;
    try {
      parsed = Json.MAPPER.readTree(text);
    } catch (JacksonException e) {
      log.warn(
          "[cdp-relay] malformed downstream frame, closing 1007: slotId={}, {}",
          slotId,
          e.getMessage());
      closeBoth(1007, "invalid JSON frame");
      return;
    }
    if (!(parsed instanceof ObjectNode) || !parsed.has("id")) {
      log.warn(
          "[cdp-relay] downstream frame is not a CDP command, closing 1007: slotId={}", slotId);
      closeBoth(1007, "invalid CDP frame");
      return;
    }
    RewritePipeline.DownstreamVerdict verdict =
        pipeline.handleCommand(new CdpFrame(parsed), connState);
    if (verdict.toUpstream()) {
      forwardUpstream(verdict.upstreamFrame());
    } else {
      sendDownstream(verdict.clientResponse());
      if (verdict.closeDownstreamAfterSend()) {

        closeBoth(1000, "browser closed by client");
      }
    }
  }

  @Override
  public void onFrame(JsonNode frame, String methodOfPendingCommand) {
    RewritePipeline.UpstreamVerdict verdict =
        pipeline.handleUpstream(frame, methodOfPendingCommand, connState);
    if (verdict.toDownstream()) {
      sendDownstream(verdict.downstreamFrame());
    }
    for (JsonNode own : verdict.ownCommands()) {
      sendOwn(own.path("method").asString(), own.path("params"));
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  @Override
  public void closeBoth(int code, String reason) {
    if (!closed.compareAndSet(false, true)) {
      return;
    }
    log.info("[cdp-relay] closing connection: slotId={} code={} reason={}", slotId, code, reason);
    hooks.onClose(connState);

    UpstreamConnection connection;
    synchronized (upstreamLock) {
      connection = upstream;
    }
    if (connection != null) {
      connection.close(code, reason);
    }
    try {
      downstream.close(new CloseStatus(code, reason));
    } catch (IOException e) {
      log.warn("[cdp-relay] downstream close failed: slotId={}, {}", slotId, e.toString());
    }
  }

  @Override
  public String slotId() {
    return slotId;
  }

  @Override
  public void onOwnResponse(long ownId, JsonNode result) {
    String method = ownMethods.remove(ownId);
    if (result.has("error")) {
      log.warn(
          "[cdp-relay] own command failed: slotId={} method={} ownId={} error={}",
          slotId,
          method,
          ownId,
          result.path("error"));
      if (METHOD_SET_AUTO_ATTACH.equals(method)) {
        closeBoth(1011, "auto-attach setup failed");
      }
    } else {
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] own command ok: slotId={} method={} ownId={}", slotId, method, ownId);
      }
    }
  }

  @Override
  public void onClosed(int code, String reason) {

    closeBoth(code == 1006 ? 1011 : code, reason);
  }

  private static JsonNode autoAttachParams() {
    return Json.MAPPER
        .createObjectNode()
        .put("autoAttach", true)
        .put("waitForDebuggerOnStart", true)
        .put("flatten", true);
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  private void forwardUpstream(JsonNode frame) {
    synchronized (upstreamLock) {
      if (upstream == null) {
        pendingUpstream.add(frame);
        return;
      }
      upstream.sendCommand(frame.path("id").asLong(), frame);
    }
  }

  private void sendOwn(String method, JsonNode params) {
    UpstreamConnection connection = upstream;
    if (connection == null) {
      log.warn(
          "[cdp-relay] own command dropped before upstream ready: slotId={} method={}",
          slotId,
          method);
      return;
    }
    long ownId = connection.sendOwn(method, params);
    ownMethods.put(ownId, method);
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  private void sendDownstream(JsonNode frame) {
    synchronized (sendLock) {
      try {
        downstream.sendMessage(new TextMessage(Json.MAPPER.writeValueAsString(frame)));
      } catch (IOException | IllegalStateException e) {
        log.warn(
            "[cdp-relay] downstream send failed, closing 1011: slotId={}, {}",
            slotId,
            e.toString());
        closeBoth(1011, "downstream send failed");
      }
    }
  }

  private final class ConnStateImpl implements RewritePipeline.ConnState {

    @Override
    public String slotId() {
      return slotId;
    }

    @Override
    public String contextId() {
      return contextId;
    }

    @Override
    public Set<String> allowedTargetIds() {
      return Collections.unmodifiableSet(allowedTargetIds);
    }

    @Override
    public Set<String> allowedSessionIds() {
      return Collections.unmodifiableSet(allowedSessionIds);
    }

    @Override
    public void allowTarget(String targetId) {
      allowedTargetIds.add(targetId);
    }

    @Override
    public void allowSession(String sessionId) {
      allowedSessionIds.add(sessionId);
    }

    @Override
    public void revokeTarget(String targetId) {
      allowedTargetIds.remove(targetId);
    }

    @Override
    public void revokeSession(String sessionId) {
      allowedSessionIds.remove(sessionId);
    }
  }
}
