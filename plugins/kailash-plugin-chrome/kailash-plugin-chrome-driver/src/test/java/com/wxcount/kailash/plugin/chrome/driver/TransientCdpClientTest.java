/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.common.exception.InternalErrorException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransientCdpClientTest {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
  private static final Duration FAST_RESPONSE = Duration.ofMillis(300);

  @Test
  void sendPairsResponseByIdAndIgnoresEventFrames() throws Exception {
    try (LoopbackWsServer server = LoopbackWsServer.scripted(LoopbackWsServer.Mode.ECHO)) {
      try (TransientCdpClient client = open(server)) {

        JsonNode first = client.send("Target.getTargets", null, JsonNode.class);
        assertThat(first.path("echo").asLong()).isEqualTo(1);
        JsonNode second = client.send("Browser.getVersion", null, JsonNode.class);
        assertThat(second.path("echo").asLong()).isEqualTo(2);
        assertThat(server.sawCommand("Target.getTargets")).isTrue();
        assertThat(server.sawCommand("Browser.getVersion")).isTrue();
      }
    }
  }

  @Test
  void errorResponseThrowsCdpCommandException() throws Exception {
    try (LoopbackWsServer server = LoopbackWsServer.scripted(LoopbackWsServer.Mode.ERROR)) {
      try (TransientCdpClient client = open(server)) {
        assertThatThrownBy(() -> client.send("Target.createBrowserContext", null, JsonNode.class))
            .isInstanceOf(TransientCdpClient.CdpCommandException.class)
            .hasMessageContaining("boom");
      }
    }
  }

  @Test
  void neverAnsweredTimesOut() throws Exception {
    try (LoopbackWsServer server = LoopbackWsServer.scripted(LoopbackWsServer.Mode.SILENT)) {
      try (TransientCdpClient client = open(server)) {
        assertThatThrownBy(() -> client.send("Target.getTargets", null, JsonNode.class))
            .isInstanceOf(InternalErrorException.class)
            .hasMessageContaining("timed out awaiting CDP response");
      }
    }
  }

  @Test
  void connectionDeathFailsPendingAndCloseIsTolerated() throws Exception {
    try (LoopbackWsServer server =
        LoopbackWsServer.scripted(LoopbackWsServer.Mode.DIE_ON_COMMAND)) {
      TransientCdpClient client = open(server);

      assertThatThrownBy(() -> client.send("Target.getTargets", null, JsonNode.class))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("closed by peer");

      client.close();
    }
  }

  @Test
  void garbageFrameFailsPendingViaOnError() throws Exception {
    try (LoopbackWsServer server = LoopbackWsServer.scripted(LoopbackWsServer.Mode.GARBAGE)) {
      try (TransientCdpClient client = open(server)) {

        assertThatThrownBy(() -> client.send("Target.getTargets", null, JsonNode.class))
            .isInstanceOf(InternalErrorException.class);
      }
    }
  }

  @Test
  void openFailsFastOnDeadPort() {

    int deadPort = deadPort();
    assertThatThrownBy(
            () ->
                TransientCdpClient.open(
                    "http://127.0.0.1:" + deadPort, CONNECT_TIMEOUT, FAST_RESPONSE))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("failed to open transient CDP connection");
  }

  @Test
  void openFailsOnNon200Discovery() throws Exception {
    try (LoopbackWsServer server = LoopbackWsServer.scripted(LoopbackWsServer.Mode.DISCOVERY_500)) {
      assertThatThrownBy(() -> open(server))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("failed to open transient CDP connection");
    }
  }

  @Test
  void openFailsOnDiscoveryWithoutWsUrl() throws Exception {
    try (LoopbackWsServer server =
        LoopbackWsServer.scripted(LoopbackWsServer.Mode.DISCOVERY_NO_WS_URL)) {
      assertThatThrownBy(() -> open(server))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("failed to open transient CDP connection");
    }
  }

  @Test
  void interruptedWhileAwaitingThrowsAndRestoresFlag() throws Exception {
    try (LoopbackWsServer server = LoopbackWsServer.scripted(LoopbackWsServer.Mode.SILENT)) {

      try (TransientCdpClient client =
          TransientCdpClient.open(server.httpBase(), CONNECT_TIMEOUT, Duration.ofSeconds(10))) {
        AtomicBoolean interrupted = new AtomicBoolean();
        Thread waiter =
            new Thread(
                () -> {
                  try {
                    client.send("Target.getTargets", null, JsonNode.class);
                  } catch (InternalErrorException e) {
                    interrupted.set(
                        e.getMessage() != null && e.getMessage().contains("interrupted"));
                  }
                });
        waiter.start();
        Thread.sleep(150);
        waiter.interrupt();
        waiter.join(TimeUnit.SECONDS.toMillis(5));
        assertThat(interrupted.get()).as("interrupt during wait takes interrupt branch").isTrue();
        assertThat(Thread.currentThread().isInterrupted()).as("main thread untouched").isFalse();
      }
    }
  }

  private static TransientCdpClient open(LoopbackWsServer server) {
    return TransientCdpClient.open(server.httpBase(), CONNECT_TIMEOUT, FAST_RESPONSE);
  }

  private static int deadPort() {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final class LoopbackWsServer implements AutoCloseable {

    enum Mode {
      ECHO,
      ERROR,
      SILENT,
      DIE_ON_COMMAND,
      GARBAGE,
      DISCOVERY_500,
      DISCOVERY_NO_WS_URL,
    }

    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private final ServerSocket serverSocket;
    private final Mode mode;
    private final Thread loop;
    private final java.util.List<String> seenCommands =
        new java.util.concurrent.CopyOnWriteArrayList<>();

    private LoopbackWsServer(Mode mode) throws IOException {
      this.serverSocket = new ServerSocket(0);
      this.mode = mode;
      this.loop = new Thread(this::acceptLoop, "loopback-ws-" + mode);
      this.loop.setDaemon(true);
      this.loop.start();
    }

    static LoopbackWsServer scripted(Mode mode) throws IOException {
      return new LoopbackWsServer(mode);
    }

    String httpBase() {
      return "http://127.0.0.1:" + serverSocket.getLocalPort();
    }

    boolean sawCommand(String method) {
      return seenCommands.contains(method);
    }

    private void acceptLoop() {
      try {
        while (!serverSocket.isClosed()) {
          Socket socket = serverSocket.accept();
          try {
            handle(socket);
          } catch (Exception e) {

            closeQuietly(socket);
          }
        }

      } catch (IOException e) {

      }
    }

    private void handle(Socket socket) throws Exception {
      String headers = readHttpHead(socket.getInputStream());
      if (!headers.contains("Upgrade: websocket")) {
        writeDiscovery(socket.getOutputStream());
        closeQuietly(socket);
        return;
      }
      write101(socket.getOutputStream(), wsAccept(headers));
      switch (mode) {
        case ECHO -> echoCommands(socket);
        case ERROR -> answerWithError(socket);
        case SILENT -> holdUntilPeerLeaves(socket);
        case DIE_ON_COMMAND -> {
          readFrame(socket.getInputStream());
          closeQuietly(socket);
        }
        case GARBAGE -> {
          readFrame(socket.getInputStream());
          socket.getOutputStream().write(new byte[] {(byte) 0xFF, (byte) 0xFF, 0x00, 0x01});
          socket.getOutputStream().flush();
          holdUntilPeerLeaves(socket);
        }
        default -> closeQuietly(socket);
      }
    }

    private void echoCommands(Socket socket) throws IOException {
      while (true) {
        Frame frame;
        try {
          frame = readFrame(socket.getInputStream());
        } catch (IOException e) {
          return;
        }
        if (frame == null) {
          return;
        }
        if (frame.opcode() == 0x8) {
          socket.getOutputStream().write(closeFrame());
          socket.getOutputStream().flush();
          return;
        }
        if (frame.opcode() != 1) {
          continue;
        }
        String command = frame.text();
        long id = Json.idOf(command);
        seenCommands.add(Json.methodOf(command));
        OutputStream out = socket.getOutputStream();
        out.write(textFrame("{\"method\":\"Page.loadEventFired\"}"));
        out.write(textFrame("{\"id\":" + id + ",\"result\":{\"echo\":" + id + "}}"));
        out.flush();
      }
    }

    private void answerWithError(Socket socket) throws IOException {
      Frame frame = readFrame(socket.getInputStream());
      if (frame == null) {
        return;
      }
      String command = frame.text();
      seenCommands.add(Json.methodOf(command));
      long id = Json.idOf(command);
      OutputStream out = socket.getOutputStream();
      out.write(textFrame("{\"id\":" + id + ",\"error\":{\"code\":-32000,\"message\":\"boom\"}}"));
      out.flush();
      holdUntilPeerLeaves(socket);
    }

    private void holdUntilPeerLeaves(Socket socket) throws IOException {
      try {
        while (true) {
          Frame frame = readFrame(socket.getInputStream());
          if (frame == null) {
            return;
          }
          if (frame.opcode() == 0x8) {
            socket.getOutputStream().write(closeFrame());
            socket.getOutputStream().flush();
            return;
          }
        }

      } catch (IOException e) {

      } finally {
        closeQuietly(socket);
      }
    }

    private void writeDiscovery(OutputStream out) throws IOException {
      String body =
          switch (mode) {
            case DISCOVERY_500 -> null;
            case DISCOVERY_NO_WS_URL -> "{}";
            default ->
                "{\"webSocketDebuggerUrl\":\"ws://127.0.0.1:"
                    + serverSocket.getLocalPort()
                    + "/ws\"}";
          };
      if (body == null) {
        out.write(
            "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n"
                .getBytes(StandardCharsets.UTF_8));
      } else {
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                    + payload.length
                    + "\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(payload);
      }
      out.flush();
    }

    private static void write101(OutputStream out, String acceptKey) throws IOException {
      out.write(
          ("HTTP/1.1 101 Switching Protocols\r\n"
                  + "Upgrade: websocket\r\n"
                  + "Connection: Upgrade\r\n"
                  + "Sec-WebSocket-Accept: "
                  + acceptKey
                  + "\r\n\r\n")
              .getBytes(StandardCharsets.UTF_8));
      out.flush();
    }

    private static String readHttpHead(InputStream in) throws IOException {
      StringBuilder head = new StringBuilder();
      int prev3 = -1, prev2 = -1, prev1 = -1;
      int current;
      while ((current = in.read()) != -1) {
        head.append((char) current);
        if (prev3 == '\r' && prev2 == '\n' && prev1 == '\r' && current == '\n') {
          break;
        }
        prev3 = prev2;
        prev2 = prev1;
        prev1 = current;
      }
      return head.toString();
    }

    private static String wsAccept(String headers) {
      String key = null;
      for (String line : headers.split("\r\n")) {
        if (line.toLowerCase(java.util.Locale.ROOT).startsWith("sec-websocket-key:")) {
          key = line.substring("sec-websocket-key:".length()).trim();
        }
      }
      if (key == null) {
        throw new IllegalStateException("upgrade request missing Sec-WebSocket-Key");
      }
      try {
        byte[] digest =
            MessageDigest.getInstance("SHA-1")
                .digest((key + WS_GUID).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(digest);
      } catch (NoSuchAlgorithmException e) {
        throw new IllegalStateException(e);
      }
    }

    private record Frame(int opcode, String text) {}

    private static Frame readFrame(InputStream in) throws IOException {
      int b0 = in.read();
      if (b0 == -1) {
        return null;
      }
      int b1 = in.read();
      if (b1 == -1) {
        return null;
      }
      int opcode = b0 & 0x0F;
      boolean masked = (b1 & 0x80) != 0;
      long length = b1 & 0x7F;
      if (length == 126) {
        length = ((long) in.read() << 8) | in.read();
      }
      byte[] mask = new byte[4];
      if (masked) {
        int read = in.read(mask);
        if (read < 4) {
          return null;
        }
      }
      byte[] payload = in.readNBytes((int) length);
      if (masked) {
        for (int i = 0; i < payload.length; i++) {
          payload[i] ^= mask[i & 3];
        }
      }
      return new Frame(opcode, new String(payload, StandardCharsets.UTF_8));
    }

    private static byte[] closeFrame() {
      return new byte[] {(byte) 0x88, 0x02, 0x03, (byte) 0xE8};
    }

    private static byte[] textFrame(String text) {
      byte[] payload = text.getBytes(StandardCharsets.UTF_8);
      java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
      out.write(0x81);
      if (payload.length < 126) {
        out.write(payload.length);
      } else {
        out.write(126);
        out.write((payload.length >>> 8) & 0xFF);
        out.write(payload.length & 0xFF);
      }
      out.write(payload, 0, payload.length);
      return out.toByteArray();
    }

    private static void closeQuietly(Socket socket) {
      try {
        socket.close();

      } catch (IOException e) {

      }
    }

    @Override
    public void close() throws IOException {
      serverSocket.close();
    }

    private static final class Json {
      static long idOf(String frame) {
        return Long.parseLong(field(frame, "\"id\":"));
      }

      static String methodOf(String frame) {
        int start = frame.indexOf("\"method\":\"") + "\"method\":\"".length();
        return frame.substring(start, frame.indexOf('"', start));
      }

      private static String field(String frame, String marker) {
        int start = frame.indexOf(marker) + marker.length();
        int end = start;
        while (end < frame.length() && Character.isDigit(frame.charAt(end))) {
          end++;
        }
        return frame.substring(start, end);
      }
    }
  }
}
