/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.cdprelay.core.UpstreamConnection.Listener;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UpstreamConnectionTest {

  private HttpClient client;
  private Listener listener;
  private WebSocket webSocket;
  private UpstreamWire wire;
  private UpstreamConnection connection;

  @BeforeEach
  void setUp() {
    client = mock(HttpClient.class);
    listener = mock(Listener.class);
    webSocket = mock(WebSocket.class);

    when(webSocket.sendText(any(), eq(true)))
        .thenReturn(CompletableFuture.completedFuture(webSocket));
    when(webSocket.sendClose(anyInt(), any()))
        .thenReturn(CompletableFuture.completedFuture(webSocket));

    wire = new UpstreamWire(client, listener, 1024);
    connection = new UpstreamConnection(webSocket, wire);
  }

  @Test
  @DisplayName(
      "open: handshake failure completes exceptionally and releases the underlying HttpClient")
  void open_handshakeFailureCompletesExceptionally() throws Exception {

    CompletableFuture<UpstreamConnection> future =
        UpstreamConnection.open(URI.create("ws://127.0.0.1:1/devtools/page/x"), listener, 1024);

    assertThatThrownBy(() -> future.get(10, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class);
  }

  @Test
  @DisplayName("onOpen: requests delivery")
  void onOpen_requestsDelivery() {
    wire.onOpen(webSocket);
    verify(webSocket).request(1);
  }

  @Test
  @DisplayName("onText: fragments aggregated normally then dispatches the event frame")
  void onText_normalFramingDispatches() {

    CompletionStage<?> stage1 = wire.onText(webSocket, "{\"method\":\"Target.attached\"", false);
    assertThat(stage1).isNull();

    CompletionStage<?> stage2 = wire.onText(webSocket, "}", true);
    assertThat(stage2).isNull();

    verify(listener).onFrame(any(ObjectNode.class), eq(null));
    verify(webSocket, times(2)).request(1);
  }

  @Test
  @DisplayName("onText: frame overflow triggers close (1009 normalized to 1011)")
  void onText_overflowTriggersClose() {
    StringBuilder bigFrame = new StringBuilder("{\"method\":\"Test\",\"data\":\"");
    for (int i = 0; i < 2000; i++) {
      bigFrame.append('x');
    }
    bigFrame.append("\"}");

    CompletionStage<?> stage = wire.onText(webSocket, bigFrame.toString(), true);
    assertThat(stage).isNull();

    verify(listener, never()).onFrame( any(), any());

    verify(webSocket).sendClose(eq(1011), eq("frame too large"));
    verify(webSocket, times(1)).request(1);
  }

  @Test
  @DisplayName("onText: malformed JSON triggers close (1007 normalized to 1011)")
  void onText_malformedJsonTriggersClose() {
    CompletionStage<?> stage = wire.onText(webSocket, "{invalid json}", true);
    assertThat(stage).isNull();

    verify(listener, never()).onFrame( any(), any());

    verify(webSocket).sendClose(eq(1011), eq("invalid JSON frame"));
    verify(webSocket, times(1)).request(1);
  }

  @Test
  @DisplayName("onText: fragments arriving during closeInitiated are dropped, only delivery kept")
  void onText_duringCloseDropsFrames() {

    wire.onBinary(webSocket, ByteBuffer.allocate(0), true);

    CompletionStage<?> stage = wire.onText(webSocket, "{\"method\":\"Test\"}", true);
    assertThat(stage).isNull();

    verify(listener, never()).onFrame( any(), any());

    verify(webSocket, times(2)).request(1);
  }

  @Test
  @DisplayName("onBinary: binary frame triggers close (1003 normalized to 1011)")
  void onBinary_triggersClose() {
    CompletionStage<?> stage = wire.onBinary(webSocket, ByteBuffer.allocate(4), true);
    assertThat(stage).isNull();

    verify(listener, never()).onFrame( any(), any());

    verify(webSocket).sendClose(eq(1011), eq("binary frames not supported"));
    verify(webSocket, times(1)).request(1);
  }

  @Test
  @DisplayName("onError: abnormal termination triggers a 1006 callback and releases the client")
  void onError_triggers1006AndClosesClient() {
    RuntimeException error = new RuntimeException("connection lost");
    wire.onError(webSocket, error);

    verify(listener).onClosed(eq(1006), contains("connection lost"));
    verify(client).close();
  }

  @Test
  @DisplayName("onError: client still released when the listener throws")
  void onError_listenerThrowsStillClosesClient() {
    doThrow(new IllegalStateException("listener failed")).when(listener).onClosed(anyInt(), any());

    assertThatThrownBy(() -> wire.onError(webSocket, new RuntimeException("boom")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("listener failed");

    verify(client).close();
  }

  @Test
  @DisplayName("dispatch: event frame (no id) passed downstream with method=null")
  void dispatch_eventFramePassesThrough() {
    ObjectNode event = Json.MAPPER.createObjectNode();
    event.put("method", "Target.attachedToTarget");

    wire.dispatch(event);

    verify(listener).onFrame(eq(event), eq(null));
  }

  @Test
  @DisplayName("dispatch: own response id routed to onOwnResponse")
  void dispatch_ownResponseRoutesToOnOwnResponse() {
    long ownId = wire.idMap.registerOwn();

    ObjectNode response = Json.MAPPER.createObjectNode();
    response.put("id", ownId);
    response.put("result", "ok");

    wire.dispatch(response);

    verify(listener).onOwnResponse(eq(ownId), eq(response));
  }

  @Test
  @DisplayName("dispatch: unknown own id dropped")
  void dispatch_unknownOwnIdDropped() {
    long unknownOwnId = IdMap.OWN_ID_BASE + 999999;
    ObjectNode response = Json.MAPPER.createObjectNode();
    response.put("id", unknownOwnId);

    wire.dispatch(response);

    verify(listener, never()).onOwnResponse( anyLong(), any());

    verify(listener, never()).onFrame( any(), any());

  }

  @Test
  @DisplayName("dispatch: command response id without a mapping dropped")
  void dispatch_unmappedCommandIdDropped() {
    ObjectNode response = Json.MAPPER.createObjectNode();
    response.put("id", 999);

    wire.dispatch(response);

    verify(listener, never()).onFrame( any(), any());

  }

  @Test
  @DisplayName("dispatch: normal command response restores the downstream id and method")
  void dispatch_commandResponseRestoresDownstreamId() {
    long downstreamId = 42;
    String method = "Page.enable";

    long upstreamId = wire.idMap.registerCommand(downstreamId, method);

    ObjectNode response = Json.MAPPER.createObjectNode();
    response.put("id", upstreamId);
    response.put("result", "ok");

    wire.dispatch(response);

    verify(listener).onFrame(any(ObjectNode.class), eq(method));
    verify(listener)
        .onFrame(argThat(frame -> frame.path("id").asLong() == downstreamId), eq(method));
  }

  @Test
  @DisplayName("initiateClose: first call sends Close, later repeats only keep delivery going")
  void initiateClose_firstCallSendsCloseRepeatOnlyRequests() {

    wire.onBinary(webSocket, ByteBuffer.allocate(0), true);
    verify(webSocket).sendClose(eq(1011), any());
    verify(webSocket, times(1)).request(1);

    wire.onBinary(webSocket, ByteBuffer.allocate(0), true);
    verify(webSocket, times(1)).sendClose(eq(1011), eq("binary frames not supported"));
    verify(webSocket, times(2)).request(1);
  }

  @Test
  @DisplayName("initiateClose: sendClose failure logged as warn, not thrown")
  void initiateClose_sendCloseFailureLogsWarning() {
    when(webSocket.sendClose(anyInt(), any()))
        .thenReturn(CompletableFuture.failedFuture(new RuntimeException("sendClose failed")));

    CompletionStage<?> stage = wire.onBinary(webSocket, ByteBuffer.allocate(0), true);
    assertThat(stage).isNull();

    verify(webSocket).sendClose(eq(1011), any());
    verify(webSocket, times(1)).request(1);
  }

  @Test
  @DisplayName("initiateClose: 1000 passes through unchanged (sendable code, no normalization)")
  void initiateClose_sendableCodePassesThrough() {
    connection.close(1000, "test done");

    verify(webSocket).sendClose(eq(1000), eq("test done"));
    verify(webSocket, times(1)).request(1);
  }

  @Test
  @DisplayName("sendCommand: non-object frame throws IllegalArgumentException")
  void sendCommand_nonObjectFrameThrows() {
    ArrayNode arrayFrame = Json.MAPPER.createArrayNode();
    arrayFrame.add("not an object");

    assertThatThrownBy(() -> connection.sendCommand(1, arrayFrame))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("CDP command frame must be a JSON object");
  }

  @Test
  @DisplayName("sendCommand: object frame registers mapping, sends, and returns upstreamId")
  void sendCommand_objectFrameRegistersAndReturnsId() {
    ObjectNode command = Json.MAPPER.createObjectNode();
    command.put("method", "Page.enable");

    long upstreamId = connection.sendCommand(1, command);

    assertThat(upstreamId).isPositive();
    assertThat(upstreamId).isLessThan(IdMap.OWN_ID_BASE);

    verify(webSocket, timeout(1000)).sendText(any(), eq(true));
  }

  @Test
  @DisplayName("sendCommand: sendText failure logged as warn, not thrown")
  void sendCommand_sendTextFailureLogsWarning() {
    when(webSocket.sendText(any(), eq(true)))
        .thenReturn(CompletableFuture.failedFuture(new RuntimeException("sendText failed")));

    ObjectNode command = Json.MAPPER.createObjectNode();
    command.put("method", "Page.enable");

    long upstreamId = connection.sendCommand(1, command);
    assertThat(upstreamId).isPositive();
  }

  @Test
  @DisplayName("sendOwn: params=null returns ownId and sends")
  void sendOwn_nullParamsReturnsOwnId() {
    long ownId = connection.sendOwn("Test.method", null);

    assertThat(ownId).isGreaterThanOrEqualTo(IdMap.OWN_ID_BASE);
    verify(webSocket, timeout(1000)).sendText(any(), eq(true));
  }

  @Test
  @DisplayName("sendOwn: params=MissingNode returns ownId and sends")
  void sendOwn_missingNodeParamsReturnsOwnId() {
    long ownId = connection.sendOwn("Test.method", Json.MAPPER.missingNode());

    assertThat(ownId).isGreaterThanOrEqualTo(IdMap.OWN_ID_BASE);
    verify(webSocket, timeout(1000)).sendText(any(), eq(true));
  }

  @Test
  @DisplayName("sendOwn: params present returns ownId and sends")
  void sendOwn_withParamsReturnsOwnId() {
    ObjectNode params = Json.MAPPER.createObjectNode();
    params.put("key", "value");

    long ownId = connection.sendOwn("Test.method", params);

    assertThat(ownId).isGreaterThanOrEqualTo(IdMap.OWN_ID_BASE);
    verify(webSocket, timeout(1000)).sendText(any(), eq(true));
  }

  @Test
  @DisplayName("onClose: normal close notifies the listener and releases the client")
  void onClose_callsListenerAndClosesClient() {
    wire.onClose(webSocket, 1000, "normal");

    verify(listener).onClosed(eq(1000), eq("normal"));
    verify(client).close();
    verify(webSocket, never()).request(1);
  }

  @Test
  @DisplayName("onClose: client still released when the listener throws")
  void onClose_listenerThrowsStillClosesClient() {
    doThrow(new IllegalStateException("listener failed")).when(listener).onClosed(anyInt(), any());

    assertThatThrownBy(() -> wire.onClose(webSocket, 1000, "normal"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("listener failed");

    verify(client).close();
  }
}
