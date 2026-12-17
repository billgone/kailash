/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.net.InetAddress;
import java.net.URI;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class EndpointGuard {

  private EndpointGuard() {}

  public static void check(String endpointOrUrl) {
    if (endpointOrUrl == null || endpointOrUrl.isBlank()) {
      return;
    }

    if (endpointOrUrl.startsWith("stub://")) {
      return;
    }
    String url = endpointOrUrl;
    if (url.startsWith("jdbc:")) {
      url = url.substring(5);
    }
    String host = extractHost(url);
    if (host == null || host.isEmpty()) {
      throw badRequest("no host in url: " + endpointOrUrl);
    }
    InetAddress[] addresses;
    try {
      addresses = InetAddress.getAllByName(host);
    } catch (Exception e) {

      if (log.isDebugEnabled()) {
        log.debug("[endpoint-guard] DNS resolution failed for host={}, passing to probe", host, e);
      }
      return;
    }
    for (InetAddress addr : addresses) {
      if (addr.isLinkLocalAddress()) {
        throw badRequest("forbidden link-local address: " + addr.getHostAddress());
      }
    }
  }

  private static String extractHost(String url) {
    try {
      if (url.contains("://")) {
        return new URI(url).getHost();
      }
      return new URI("dummy-scheme://" + url).getHost();
    } catch (Exception e) {
      return null;
    }
  }

  private static BadRequestException badRequest(String msg) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, msg);
  }
}
