/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;

@JsonTypeName("client-test")
final class ClientTestConnection extends ResourceConnection {

  private ClientTestConnection() {
    super();
  }

  static ClientTestConnection of(String scheme, String host, Integer port) {
    ClientTestConnection connection = new ClientTestConnection();
    connection.setScheme(scheme);
    connection.setHost(host);
    connection.setPort(port);
    return connection;
  }

  @Override
  public String category() {
    return "client-test";
  }
}
