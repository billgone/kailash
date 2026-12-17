/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EndpointGuardTest {

  @Test
  void metadataAddressRejected() {
    assertThrows(
        BadRequestException.class,
        () -> EndpointGuard.check("http://169.254.169.254/latest/meta-data"),
        "169.254.169.254 (AWS/GCP metadata) should be rejected");
  }

  @Test
  void linkLocalAddressRejected() {

    assertThrows(
        BadRequestException.class,
        () -> EndpointGuard.check("http://[fe80::1]/"),
        "fe80::1 (IPv6 link-local) should be rejected");
  }

  @Test
  void loopbackV6Allowed() {

    assertDoesNotThrow(
        () -> EndpointGuard.check("http://[::1]:8080/"),
        "::1 (IPv6 loopback) should be allowed, consistent with 127/8");
  }

  @Test
  void rfc1918Allowed() {
    assertDoesNotThrow(
        () -> EndpointGuard.check("http://192.168.1.100:8080"),
        "RFC1918 192.168.x should be allowed");
    assertDoesNotThrow(
        () -> EndpointGuard.check("http://10.0.0.5:3306"), "RFC1918 10.x should be allowed");
    assertDoesNotThrow(
        () -> EndpointGuard.check("http://172.16.0.1:5432"), "RFC1918 172.16.x should be allowed");
  }

  @Test
  void loopbackV4Allowed() {
    assertDoesNotThrow(
        () -> EndpointGuard.check("http://127.0.0.1:8080"),
        "127.0.0.1 (IPv4 loopback) should be allowed for local instances");
  }

  @Test
  void jdbcPrefixStripped_internalAllowed() {
    assertDoesNotThrow(
        () -> EndpointGuard.check("jdbc:postgresql://192.168.1.100:5432/db"),
        "jdbc: prefix should be stripped and internal IP allowed");
  }

  @Test
  void jdbcPrefixStripped_metadataRejected() {
    assertThrows(
        BadRequestException.class,
        () -> EndpointGuard.check("jdbc:postgresql://169.254.169.254:5432/db"),
        "jdbc: prefix stripped but metadata IP should still be rejected");
  }

  @Test
  void unparseableHostRejected() {
    assertThrows(
        BadRequestException.class,
        () -> EndpointGuard.check("http:///no-host"),
        "URL with no host should be rejected");

    assertThrows(
        BadRequestException.class,
        () -> EndpointGuard.check("http://::1/"),
        "unbracketed IPv6 literal has null host, rejected as malformed");
  }

  @Test
  void unresolvableHostPassedToProbe() {

    assertDoesNotThrow(
        () -> EndpointGuard.check("stub://no-such-host.invalid"),
        "unresolvable host should pass guard (connectivity is the probe's call, not SSRF's)");
  }

  @Test
  void stubSchemeSkipsDnsFastPath() {

    assertDoesNotThrow(
        () -> EndpointGuard.check("stub://it-stub-mysql-race"),
        "stub:// endpoint is a non-network address, passes without DNS resolution");
  }

  @Test
  void schemelessHostPortHandled() {

    assertDoesNotThrow(
        () -> EndpointGuard.check("localhost:7077"),
        "schemeless host:port (gRPC endpoint) should be handled");
    assertDoesNotThrow(
        () -> EndpointGuard.check("192.168.1.10:6379"), "schemeless RFC1918 host:port allowed");
    assertThrows(
        BadRequestException.class,
        () -> EndpointGuard.check("169.254.169.254:80"),
        "schemeless metadata IP should still be rejected");
  }

  @Test
  void emptyUrlPassed() {
    assertDoesNotThrow(() -> EndpointGuard.check(""), "empty URL should be a no-op");
    assertDoesNotThrow(() -> EndpointGuard.check(null), "null URL should be a no-op");
  }
}
