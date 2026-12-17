/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.net.URI;

/**
 * Validates the canonical shape of an instance endpoint: a bare HTTP(S) base URL with an explicit
 * lowercase scheme, an explicit port in 1..65535, no user info, and no path, query, or fragment
 * other than a single trailing slash.
 *
 * <p>Three consumer surfaces share this validator: the engine registration chain calls it for
 * categories whose contract requires a bare HTTP endpoint; a driver calls it locally before agent
 * startup or first registration; the MinIO driver calls it before concatenating the fixed health
 * check path. Centralizing the rule here keeps every entry point from disagreeing about which
 * shapes are legal.
 *
 * <p>Accepted forms: {@code http://host:9000}, {@code https://host:443}, {@code http://host:9000/}.
 * A single trailing slash is tolerated because drivers strip it before concatenating paths; every
 * other path (including {@code //}), user info ({@code http://user:secret@host:9000}), query
 * strings (including an empty {@code ?}), and fragments (including an empty {@code #}) are
 * rejected.
 *
 * <p>The scheme must be written literally as lowercase {@code http} or {@code https} (the JDK keeps
 * the authored case, so {@code HTTPS://host:443} is rejected); the port must be explicitly present
 * and within 1..65535, which rejects both an omitted port and out-of-range values such as {@code
 * :0} or {@code :65536}. This is exactly the shape {@code MinioInstanceClients.connectionOf}
 * accepts and forwards to minio-java, so an endpoint passing here can never fail later at acquire.
 *
 * <p>WebSocket close reasons are built as {@code "register rejected: " + message} and truncated to
 * 120 bytes, so the reason word is placed before the endpoint value: a long endpoint gets cut off
 * while the reason stays visible. No explanatory sentence follows the short reason hint inside the
 * parentheses, keeping roughly 100 characters of budget for the message body.
 */
public final class EndpointShapeValidator {

  private EndpointShapeValidator() {}

  /**
   * Validates that an instance endpoint is a bare HTTP(S) URL.
   *
   * @param endpoint the endpoint declared at registration; may be null (the embedded registration
   *     path does not go through the DTO bean validation)
   * @param category the resource category, used to locate the error
   * @param instanceName the instance name, used to locate the error
   * @throws BadRequestException the endpoint is blank, malformed, not a lowercase {@code http}/
   *     {@code https} scheme, missing a host, carries user info, lacks an explicit port in
   *     1..65535, or carries a path, query, or fragment; the error code is always {@link
   *     KailashErrorCode#INVALID_ARGUMENT}
   */
  public static void requireBareHttpUrl(String endpoint, String category, String instanceName) {
    if (endpoint == null || endpoint.isBlank()) {
      throw rejected(endpoint, category, instanceName, "blank", "empty");
    }

    URI uri;
    try {
      uri = URI.create(endpoint);
    } catch (IllegalArgumentException e) {
      throw rejected(endpoint, category, instanceName, "malformed", "invalid URL", e);
    }

    String scheme = uri.getScheme();

    if (!"http".equals(scheme) && !"https".equals(scheme)) {
      throw rejected(endpoint, category, instanceName, "scheme", "must be lowercase http or https");
    }
    String host = uri.getHost();
    if (host == null || host.isEmpty()) {
      throw rejected(endpoint, category, instanceName, "host", "missing host");
    }
    if (uri.getUserInfo() != null) {
      throw rejected(endpoint, category, instanceName, "userinfo", "not allowed");
    }
    int port = uri.getPort();
    if (port == -1 || port < 1 || port > 65_535) {
      throw rejected(endpoint, category, instanceName, "port", "explicit port 1-65535 required");
    }
    String path = uri.getRawPath();
    if (path != null && !path.isEmpty() && !"/".equals(path)) {
      throw rejected(endpoint, category, instanceName, "path", "no path allowed");
    }

    if (uri.getRawQuery() != null) {
      throw rejected(endpoint, category, instanceName, "query", "no query allowed");
    }
    if (uri.getRawFragment() != null) {
      throw rejected(endpoint, category, instanceName, "fragment", "no fragment allowed");
    }
  }

  private static BadRequestException rejected(
      String endpoint, String category, String instanceName, String reason, String hint) {
    return rejected(endpoint, category, instanceName, reason, hint, null);
  }

  private static BadRequestException rejected(
      String endpoint,
      String category,
      String instanceName,
      String reason,
      String hint,
      Throwable cause) {
    String message =
        category
            + " endpoint must be bare http(s) URL ("
            + reason
            + ": "
            + hint
            + "), instance="
            + instanceName
            + ", got="
            + endpoint;
    return cause == null
        ? new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message)
        : new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message, cause);
  }
}
