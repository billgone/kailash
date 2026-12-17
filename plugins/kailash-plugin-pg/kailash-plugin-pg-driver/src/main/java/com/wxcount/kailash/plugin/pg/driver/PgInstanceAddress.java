/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;

record PgInstanceAddress(
    String host, Integer port, String database, Map<String, String> parameters) {

  private static final String PREFIX = "jdbc:postgresql://";

  static PgInstanceAddress parse(String instanceUrl) {
    if (instanceUrl == null || !instanceUrl.startsWith(PREFIX)) {
      throw badEndpoint(
          instanceUrl,
          "must be the registered form jdbc:postgresql://<host>[:<port>]/<database>[?k=v]");
    }
    String rest = instanceUrl.substring(PREFIX.length());
    int pathStart = rest.indexOf('/');
    if (pathStart < 0) {
      throw badEndpoint(instanceUrl, "no database path segment");
    }
    String pathAndQuery = rest.substring(pathStart + 1);
    int queryStart = pathAndQuery.indexOf('?');
    String database = queryStart < 0 ? pathAndQuery : pathAndQuery.substring(0, queryStart);
    if (database.isEmpty() || database.contains("/")) {
      throw badEndpoint(instanceUrl, "database path segment missing or malformed");
    }

    HostAndPort address = parseHostAndPort(rest.substring(0, pathStart), instanceUrl);
    if (address.host().isEmpty()) {
      throw badEndpoint(instanceUrl, "empty host");
    }
    Map<String, String> parameters = null;
    if (queryStart >= 0) {
      parameters = parseQuery(pathAndQuery.substring(queryStart + 1), instanceUrl);
    }
    return new PgInstanceAddress(address.host(), address.port(), database, parameters);
  }

  @SuppressWarnings("PMD.NullAssignment")
  private static HostAndPort parseHostAndPort(String authority, String instanceUrl) {
    String host;
    Integer port;
    if (authority.startsWith("[")) {

      int bracketEnd = authority.indexOf(']');
      if (bracketEnd < 0) {
        throw badEndpoint(instanceUrl, "unterminated IPv6 bracket");
      }
      host = authority.substring(1, bracketEnd);
      port = portAfter(authority, bracketEnd + 1, instanceUrl);
    } else {
      int colon = authority.lastIndexOf(':');
      if (colon < 0) {
        host = authority;
        port = null;
      } else {
        host = authority.substring(0, colon);
        port = portAfter(authority, colon, instanceUrl);
      }
    }
    return new HostAndPort(host, port);
  }

  private record HostAndPort(String host, Integer port) {}

  private static Integer portAfter(String authority, int from, String instanceUrl) {
    if (from >= authority.length() || authority.charAt(from) != ':') {
      return null;
    }
    String portPart = authority.substring(from + 1);
    if (portPart.isEmpty() || !portPart.chars().allMatch(Character::isDigit)) {
      throw badEndpoint(instanceUrl, "port is not a number: " + portPart);
    }
    return Integer.valueOf(portPart);
  }

  @SuppressWarnings({"PMD.UseConcurrentHashMap", "PMD.PrematureDeclaration"})
  private static Map<String, String> parseQuery(String query, String instanceUrl) {

    Map<String, String> parameters = new LinkedHashMap<>();
    for (String pair : query.split("&", -1)) {
      int eq = pair.indexOf('=');
      String key = eq < 0 ? pair : pair.substring(0, eq);
      String value = eq < 0 ? null : pair.substring(eq + 1);
      if (key.isEmpty()) {
        throw badEndpoint(instanceUrl, "empty query parameter key");
      }
      if (key.contains("%") || (value != null && value.contains("%"))) {
        throw badEndpoint(
            instanceUrl,
            "percent-encoded query parameter (registration must carry raw values; encoding happens"
                + " once at URL emission): "
                + pair);
      }
      if ("user".equals(key) || "password".equals(key)) {

        throw badEndpoint(
            instanceUrl,
            "instance endpoint must not carry credentials in its query ("
                + key
                + ") - register them through the registration API adminCredentials instead"
                + " (query credentials would override the per-slot credentials and leak in"
                + " plaintext URL keys)");
      }
      if ("options".equals(key)) {
        throw badEndpoint(
            instanceUrl,
            "instance endpoint already carries an options parameter - remove it from the"
                + " registration (kailash injects per-slot options for search_path)");
      }
      parameters.put(key, value);
    }
    return parameters;
  }

  private static BadRequestException badEndpoint(String instanceUrl, String detail) {
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "invalid postgresql instance endpoint: " + detail + ": " + instanceUrl);
  }
}
