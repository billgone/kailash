/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.ClientHttpResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
final class ControlPlaneErrorBody {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private ControlPlaneErrorBody() {}

  static String message(ClientHttpResponse response, int status) {
    try {
      JsonNode body = MAPPER.readTree(response.getBody());
      if (body == null) {
        return null;
      }
      JsonNode message = body.get("message");
      return message != null && message.isString() ? message.asString() : null;
    } catch (IOException | JacksonException e) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[kailash-agent] control plane error body has no readable message, status={}",
            status,
            e);
      }
      return null;
    }
  }
}
