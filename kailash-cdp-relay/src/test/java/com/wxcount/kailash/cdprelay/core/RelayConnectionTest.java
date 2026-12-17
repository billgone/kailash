/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelayConnectionTest {

  @Test
  @DisplayName(
      "foreign attachedToTarget before upstream ready: own detach is warn+dropped, no NPE,"
          + " nothing sent")
  void foreignAttachBeforeUpstreamReady_ownCommandDropped() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    JsonNode foreignAttach =
        Json.MAPPER.readTree(
            "{\"method\":\"Target.attachedToTarget\",\"params\":{\"sessionId\":\"S-f\","
                + "\"targetInfo\":{\"targetId\":\"T-f\",\"type\":\"page\","
                + "\"browserContextId\":\"ctx-other\"}}}");

    connection.onFrame(foreignAttach, null);

    verify(session, never()).sendMessage(any());

    assertThat(connection.slotId()).isEqualTo("slot-1");

    connection.closeBoth(1011, "test done");
    verify(session).close(eq(new CloseStatus(1011, "test done")));
    ArgumentCaptor<SlotRewriteContext> closed = ArgumentCaptor.forClass(SlotRewriteContext.class);
    verify(hooks).onClose(closed.capture());
    assertThat(closed.getValue().slotId()).isEqualTo("slot-1");
  }

  @Test
  @DisplayName(
      "closeBoth before upstreamReady: late upstream closed in place, no injection, no"
          + " auto-attach, no NPE")
  void closeBothBeforeUpstreamReady_lateUpstreamClosedNotInjected() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    when(hooks.rewriteCommand(any(), any())).thenReturn(CommandDecision.passThrough());
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");
    UpstreamConnection upstream = mock(UpstreamConnection.class);

    connection.onDownstreamText("{\"id\":1,\"method\":\"Page.enable\"}");

    connection.closeBoth(1000, "slot returned");
    connection.upstreamReady(upstream);

    verify(upstream).close(1000, "bridge closed before upstream ready");

    verify( upstream, never()).sendOwn(any(), any());

    verify(upstream, never()).sendCommand( anyLong(), any());

    verify(session).close(eq(new CloseStatus(1000, "slot returned")));
    ArgumentCaptor<SlotRewriteContext> closed = ArgumentCaptor.forClass(SlotRewriteContext.class);
    verify(hooks).onClose(closed.capture());
    assertThat(closed.getValue().slotId()).isEqualTo("slot-1");

    connection.closeBoth(1000, "idempotent re-close");
    verify(upstream, times(1)).close(eq(1000), eq("bridge closed before upstream ready"));
  }

  @Test
  @DisplayName(
      "Browser.close: hooks SYNTHESIZE → synthesized success sent first, then closed per"
          + " verdict (1000, browser closed by client)")
  void browserClose_synthesizesThenClosesDownstream() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    ObjectNode synthesized = Json.MAPPER.createObjectNode();
    when(hooks.rewriteCommand(any(), any())).thenReturn(CommandDecision.synthesize(synthesized));
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    connection.onDownstreamText("{\"id\":9,\"method\":\"Browser.close\"}");

    ArgumentCaptor<TextMessage> sent = ArgumentCaptor.forClass(TextMessage.class);
    verify(session).sendMessage(sent.capture());
    assertThat(Json.MAPPER.readTree(sent.getValue().getPayload()))
        .isEqualTo(Json.MAPPER.readTree("{\"id\":9,\"result\":{}}"));
    verify(session).close(eq(new CloseStatus(1000, "browser closed by client")));
    ArgumentCaptor<SlotRewriteContext> closed = ArgumentCaptor.forClass(SlotRewriteContext.class);
    verify(hooks).onClose(closed.capture());
    assertThat(closed.getValue().slotId()).isEqualTo("slot-1");

    WebSocketSession session2 = mock(WebSocketSession.class);
    CdpRelayHooks hooks2 = mock(CdpRelayHooks.class);
    when(hooks2.rewriteCommand(any(), any()))
        .thenReturn(CommandDecision.synthesize(Json.MAPPER.createObjectNode()));
    RelayConnection connection2 = new RelayConnection(session2, hooks2, "slot-1", "ctx-own");
    connection2.onDownstreamText("{\"id\":10,\"method\":\"Target.getBrowserContexts\"}");
    ArgumentCaptor<TextMessage> sent2 = ArgumentCaptor.forClass(TextMessage.class);
    verify(session2).sendMessage(sent2.capture());
    assertThat(Json.MAPPER.readTree(sent2.getValue().getPayload()))
        .isEqualTo(Json.MAPPER.readTree("{\"id\":10,\"result\":{}}"));

    verify(session2, never()).close( any( CloseStatus.class));

    connection2.closeBoth(1000, "test done");
  }

  @Test
  @DisplayName("downstream frame not valid JSON: closes 1007 (invalid JSON frame), not pipelined")
  void downstreamMalformedJson_closes1007() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    connection.onDownstreamText("{not-json");

    verify(session).close(eq(new CloseStatus(1007, "invalid JSON frame")));
    ArgumentCaptor<SlotRewriteContext> closed = ArgumentCaptor.forClass(SlotRewriteContext.class);
    verify(hooks).onClose(closed.capture());
    assertThat(closed.getValue().slotId()).isEqualTo("slot-1");

    verify(hooks, never()).rewriteCommand( any(), any());

  }

  @Test
  @DisplayName(
      "downstream frame not a CDP command (array / object without id): closes 1007"
          + " (invalid CDP frame)")
  void downstreamNonCommandFrame_closes1007() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    connection.onDownstreamText("[1,2]");
    verify(session).close(eq(new CloseStatus(1007, "invalid CDP frame")));

    WebSocketSession session2 = mock(WebSocketSession.class);
    RelayConnection connection2 = new RelayConnection(session2, hooks, "slot-2", "ctx-own");
    connection2.onDownstreamText("{\"method\":\"Page.enable\"}");
    verify(session2).close(eq(new CloseStatus(1007, "invalid CDP frame")));
  }

  @Test
  @DisplayName("own command failure (non auto-attach): warn only, bridge not closed")
  void ownResponseError_warnsButDoesNotClose() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");
    UpstreamConnection upstream = mock(UpstreamConnection.class);
    when(upstream.sendOwn(any(), any())).thenReturn(7L, 42L);

    connection.upstreamReady(upstream);
    connection.onOwnResponse(42L, Json.MAPPER.readTree("{\"error\":{\"message\":\"boom\"}}"));

    verify(session, never()).close( any( CloseStatus.class));

    connection.closeBoth(1000, "test done");
  }

  @Test
  @DisplayName("auto-attach own failure: isolation broken → fail-fast, closes 1011")
  void autoAttachOwnError_failsFastCloses1011() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");
    UpstreamConnection upstream = mock(UpstreamConnection.class);
    when(upstream.sendOwn(any(), any())).thenReturn(7L);

    connection.upstreamReady(upstream);
    connection.onOwnResponse(7L, Json.MAPPER.readTree("{\"error\":{\"message\":\"no target\"}}"));

    verify(session).close(eq(new CloseStatus(1011, "auto-attach setup failed")));
    ArgumentCaptor<SlotRewriteContext> closed = ArgumentCaptor.forClass(SlotRewriteContext.class);
    verify(hooks).onClose(closed.capture());
    assertThat(closed.getValue().slotId()).isEqualTo("slot-1");
  }

  @Test
  @DisplayName(
      "downstream send failure (session broken): closes 1011 (downstream send failed) as"
          + " final close")
  void downstreamSendFailure_closes1011() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);

    when(hooks.rewriteCommand(any(), any()))
        .thenReturn(CommandDecision.synthesize(Json.MAPPER.createObjectNode()));
    doThrow(new IllegalStateException("session broken"))
        .when(session)
        .sendMessage(any(TextMessage.class));
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    connection.onDownstreamText("{\"id\":1,\"method\":\"Target.getBrowserContexts\"}");

    verify(session).close(eq(new CloseStatus(1011, "downstream send failed")));
    ArgumentCaptor<SlotRewriteContext> closed = ArgumentCaptor.forClass(SlotRewriteContext.class);
    verify(hooks).onClose(closed.capture());
    assertThat(closed.getValue().slotId()).isEqualTo("slot-1");
  }

  @Test
  @DisplayName("downstream close IO failure: warn logged, not thrown; onClose still consumed")
  void downstreamCloseIoException_swallowedNotPropagated() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    doThrow(new IOException("tcp reset")).when(session).close(any(CloseStatus.class));
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    assertThatCode(() -> connection.closeBoth(1000, "slot returned")).doesNotThrowAnyException();

    ArgumentCaptor<SlotRewriteContext> closed = ArgumentCaptor.forClass(SlotRewriteContext.class);
    verify(hooks).onClose(closed.capture());
    assertThat(closed.getValue().slotId()).isEqualTo("slot-1");
  }

  @Test
  @DisplayName(
      "upstream 1006 (abnormal loss) → downstream maps to 1011 (RFC 6455 forbids 1006 as a"
          + " close code)")
  void upstreamAbnormalClose1006_mapsTo1011Downstream() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    connection.onClosed(1006, "abnormal loss");

    verify(session).close(eq(new CloseStatus(1011, "abnormal loss")));
  }

  @Test
  @DisplayName("connState live view: allow/revoke take effect, externally read-only (unmodifiable)")
  void connState_allowRevokeAndUnmodifiableView() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    ArgumentCaptor<RewritePipeline.ConnState> captured =
        ArgumentCaptor.forClass(RewritePipeline.ConnState.class);
    RelayConnection connection = new RelayConnection(session, hooks, "slot-1", "ctx-own");

    connection.closeBoth(1000, "capture connState");
    verify(hooks).onClose(captured.capture());
    RewritePipeline.ConnState state = captured.getValue();

    state.allowTarget("T-1");
    state.allowSession("S-1");
    assertThat(state.allowedTargetIds()).containsExactly("T-1");
    assertThat(state.allowedSessionIds()).containsExactly("S-1");
    assertThatThrownBy(() -> state.allowedTargetIds().add("T-x"))
        .isInstanceOf(UnsupportedOperationException.class);
    state.revokeTarget("T-1");
    state.revokeSession("S-1");
    assertThat(state.allowedTargetIds()).isEmpty();
    assertThat(state.allowedSessionIds()).isEmpty();
  }
}
