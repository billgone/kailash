/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;

@JsonTypeName("sdk-test")
public class SdkTestConnection extends ResourceConnection {

  private final String database;

  public SdkTestConnection(@JsonProperty("database") String database) {
    super(null, null, null);
    this.database = database;
  }

  public SdkTestConnection(String scheme, String host, Integer port, String database) {
    super(scheme, host, port);
    this.database = database;
  }

  @Override
  public String category() {
    return "sdk-test";
  }

  @JsonProperty("database")
  public String database() {
    return database;
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof SdkTestConnection other
        && java.util.Objects.equals(scheme(), other.scheme())
        && java.util.Objects.equals(host(), other.host())
        && java.util.Objects.equals(port(), other.port())
        && java.util.Objects.equals(database, other.database);
  }

  @Override
  public int hashCode() {
    return java.util.Objects.hash(scheme(), host(), port(), database);
  }
}
