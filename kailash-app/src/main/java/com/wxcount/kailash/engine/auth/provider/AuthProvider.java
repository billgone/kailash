/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.provider;

import com.wxcount.kailash.sdk.auth.AuthContext;
import jakarta.servlet.http.HttpServletRequest;

public interface AuthProvider {

  String CHANNEL_ATTRIBUTE = "kailash.auth.channel";

  String CHANNEL_BASIC = "BASIC";

  String CHANNEL_BEARER = "BEARER";

  String AUTH_MODE_HEADER = "X-Kailash-Auth-Mode";

  default String authMode() {
    return "local";
  }

  AuthContext.CurrentUser authenticate(HttpServletRequest request);

  default String wwwAuthenticateChallenge() {
    return "Bearer realm=\"kailash\"";
  }

  static String queryToken(HttpServletRequest request) {
    String query = request.getQueryString();
    if (query == null || query.isEmpty()) {
      return null;
    }
    String token = null;
    for (String pair : query.split("&")) {
      int eq = pair.indexOf('=');
      String name = eq < 0 ? pair : pair.substring(0, eq);
      String rawValue = eq < 0 ? "" : pair.substring(eq + 1);
      if ("token".equals(name) && !rawValue.isEmpty()) {
        try {
          token = java.net.URLDecoder.decode(rawValue, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {

          return null;
        }
      }
    }
    return token;
  }
}
