/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
final class EsSecurity {

  static final String USER_PREFIX = "ku_";

  static final String ROLE_PREFIX = "kr_";

  private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

  private final EsRuntime runtime;

  EsSecurity(EsRuntime runtime) {
    this.runtime = runtime;
  }

  Void putRole(InstanceHandle instance, String role, Set<String> indexes) {

    StringBuilder sb = new StringBuilder(128);
    sb.append("{\"indices\":[{\"names\":[");
    boolean first = true;
    for (String idx : indexes) {
      if (!first) {
        sb.append(',');
      }
      sb.append('"').append(idx).append('"');
      first = false;
    }
    sb.append("],\"privileges\":[\"all\"]}]}");
    EsRuntime.RawResponse resp =
        EsRuntime.performRawRequest(instance, "PUT", "/_security/role/" + role, sb.toString());
    if (resp.status() >= 300) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "put role failed: HTTP " + resp.status() + " role=" + role);
    }
    return null;
  }

  Void putUser(InstanceHandle instance, String user, String password, String role) {
    ObjectNode body = JSON_MAPPER.createObjectNode();
    body.put("password", password);
    body.putArray("roles").add(role);
    EsRuntime.RawResponse resp =
        EsRuntime.performRawRequest(
            instance, "PUT", "/_security/user/" + user, JSON_MAPPER.writeValueAsString(body));
    if (resp.status() >= 300) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "put user failed: HTTP " + resp.status() + " user=" + user);
    }
    return null;
  }

  void deleteSecurityQuietly(InstanceHandle instance, String kind, String name) {
    EsRuntime.RawResponse resp =
        EsRuntime.performRawRequest(instance, "DELETE", "/_security/" + kind + "/" + name, null);
    if (resp.status() == 404) {
      log.warn("[es-driver] delete security {} not found (idempotent skip), name={}", kind, name);
    } else if (resp.status() >= 300) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED,
          "delete security " + kind + " failed: HTTP " + resp.status() + " name=" + name);
    }
  }

  static String roleNameOf(String username) {
    if (username != null && username.startsWith(USER_PREFIX)) {
      return ROLE_PREFIX + username.substring(USER_PREFIX.length());
    }
    return ROLE_PREFIX + username;
  }

  static String validateSecurityName(String name, String kind) {
    if (name == null || name.isEmpty()) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, "es security " + kind + " must not be blank");
    }
    if (name.length() > 64) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "es security "
              + kind
              + " '"
              + name
              + "' is invalid: too long ("
              + name.length()
              + " > 64); shorten the name");
    }
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      boolean ok =
          (c >= 'a' && c <= 'z')
              || (c >= 'A' && c <= 'Z')
              || (c >= '0' && c <= '9')
              || c == '_'
              || c == '-'
              || c == '.'
              || c == '@';
      if (!ok) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "es security "
                + kind
                + " '"
                + name
                + "' is invalid: only alphanumeric and _ - . @ allowed (used in URL path and DDL"
                + " concatenation, whitelist fail-fast); use [a-zA-Z0-9_\\-.@]");
      }
    }
    return name;
  }

  boolean userExists(InstanceHandle instance, String user) {
    try {
      return runtime.submitFor(
          instance,
          SlotErrorCode.PROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () -> {
            EsRuntime.RawResponse resp =
                EsRuntime.performRawRequest(instance, "GET", "/_security/user/" + user, null);
            return resp.status() == 200;
          });
    } catch (Exception e) {
      log.error("[es-driver] userExists failed, user={}", user, e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }
}
