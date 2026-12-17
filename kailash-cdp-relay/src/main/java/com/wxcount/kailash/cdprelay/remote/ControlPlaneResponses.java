/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.kailash.cdprelay.core.Json;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.ClientHttpResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

@Slf4j
final class ControlPlaneResponses {

  private ControlPlaneResponses() {}

  static String message(ClientHttpResponse response, int status) {
    try {
      JsonNode body = Json.MAPPER.readTree(response.getBody());
      if (body == null) {
        return null;
      }
      JsonNode message = body.get("message");
      return message != null && message.isString() ? message.asString() : null;
    } catch (IOException | JacksonException e) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] control plane error body has no readable message, status={}", status, e);
      }
      return null;
    }
  }
}
