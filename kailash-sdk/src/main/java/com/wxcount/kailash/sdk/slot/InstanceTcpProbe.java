/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Instance-level TCP health probe — parses {@code host:port} out of each endpoint shape and
 * performs one TCP connection probe.
 *
 * <p>The default implementation of {@code SlotDriver#probeInstanceHealth} delegates here; a driver
 * may override it to switch to a protocol-level probe (e.g. a real cluster health API).
 *
 * <p>Parse failure (endpoint without a port / non-numeric port) throws {@link BadRequestException}
 * directly — the registration validation chain fails fast instead of returning a default value.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public final class InstanceTcpProbe {

  private InstanceTcpProbe() {}

  /**
   * Instance-level TCP health probe (the default implementation of {@code
   * SlotDriver#probeInstanceHealth} delegates here).
   *
   * @param endpoint the access endpoint (one of the per-category shapes; must contain a port, see
   *     {@link #parseHostPort(String)})
   * @param timeoutMs the connect timeout in milliseconds
   * @return up = port reachable; down = connection failed (detail carries the reason)
   * @throws BadRequestException the endpoint does not yield a {@code host:port} (no port segment or
   *     non-numeric port; {@code sys.invalid_argument})
   */
  public static InstanceHealth probe(String endpoint, int timeoutMs) {
    String hostPort = parseHostPort(endpoint);
    int colonIdx = hostPort.lastIndexOf(':');
    if (colonIdx < 0) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "endpoint has no host:port to probe (parse result: \"" + hostPort + "\"): " + endpoint);
    }
    String host = hostPort.substring(0, colonIdx);
    String portSegment = hostPort.substring(colonIdx + 1);
    final int port;
    try {
      port = Integer.parseInt(portSegment);
    } catch (NumberFormatException e) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "endpoint port is not numeric (parse result: \"" + hostPort + "\"): " + endpoint,
          e);
    }
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(host, port), timeoutMs);
      return InstanceHealth.up("tcp " + hostPort + " reachable");
    } catch (IOException e) {
      return InstanceHealth.down("tcp " + hostPort + " unreachable: " + e.getMessage());
    }
  }

  /**
   * Parses the "[scheme:][//][userinfo@]host:port[/path]" shape down to {@code host:port}.
   *
   * <p>Covers the existing registered endpoint shapes: redis with userinfo ({@code
   * redis://:pw@db:6379}), JDBC with a path ({@code jdbc:postgresql://db:5432/kailash}), and bare
   * http ({@code http://db:9200}). For the {@code jdbc:postgresql://} prefix the {@code "://"}
   * appears only once ({@code jdbc:postgresql} sits entirely in the scheme segment), so {@code
   * indexOf("://")} lands after it and the result is correct.
   *
   * @param endpoint the raw endpoint
   * @return the {@code host:port} (what remains after stripping scheme/userinfo/path)
   */
  public static String parseHostPort(String endpoint) {
    String s = endpoint;
    int schemeIdx = s.indexOf("://");
    if (schemeIdx >= 0) {
      s = s.substring(schemeIdx + 3);
    }
    int atIdx = s.lastIndexOf('@');
    if (atIdx >= 0) {
      s = s.substring(atIdx + 1);
    }
    int slashIdx = s.indexOf('/');
    if (slashIdx >= 0) {
      s = s.substring(0, slashIdx);
    }
    return s;
  }
}
