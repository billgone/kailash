/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.Ed25519Signer;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.jwk.gen.OctetKeyPairGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public final class ExternalAuthTestSupport {

  public static final String ISSUER = "https://iam.example.test";

  public static final String AUDIENCE = "tangka-user";

  public static final String KID = "it-signing-key-1";

  public static final String USER_SUB = "V1StGXR8_Z5jdHi6B-myT";

  public static final String ROOT_SUB = "RootNg7kYv2qXb4wz9-aBc";

  public static final String TENANT_CODE = "t-it";

  public static final String IAM_TOKEN = "it-directory-service-token";

  public static final String DIRECTORY_JSON =
      "["
          + "{\"id\":\""
          + USER_SUB
          + "\",\"username\":\"zhangsan\",\"displayName\":\"Zhang San\","
          + "\"primaryEmail\":\"zhangsan@example.com\",\"status\":\"active\","
          + "\"roles\":[\"KB_VIEWER\"],\"teams\":[{\"teamId\":\"team-1\",\"teamCode\":\"dev\","
          + "\"isPrimary\":true,\"positionCode\":\"eng\"}]},"
          + "{\"id\":\""
          + ROOT_SUB
          + "\",\"username\":\"root-ish\",\"displayName\":\"Root-ish\","
          + "\"primaryEmail\":\"root@example.com\",\"status\":\"active\","
          + "\"roles\":[\"KAILASH_ROOT\"],\"teams\":[]}"
          + "]";

  private static final long TOKEN_TTL_SECONDS = 3600;

  private static final OctetKeyPair SIGNING_KEY = generateKey(KID);

  private static final AtomicReference<HttpServer> DIRECTORY_SERVER = new AtomicReference<>();

  private static final AtomicReference<HttpServer> JWKS_SERVER = new AtomicReference<>();

  static {

    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(
                () -> {
                  stopQuietly(DIRECTORY_SERVER.get());
                  stopQuietly(JWKS_SERVER.get());
                },
                "kailash-it-external-mocks-shutdown"));
  }

  private ExternalAuthTestSupport() {}

  public static String userToken() {
    return signToken(USER_SUB, "Zhang San", List.of("KB_VIEWER"));
  }

  public static String rootToken() {
    return signToken(ROOT_SUB, "root-ish", List.of("KAILASH_ROOT"));
  }

  public static String signToken(String sub, String name, List<String> roles) {
    try {
      JWTClaimsSet.Builder claims =
          new JWTClaimsSet.Builder()
              .issuer(ISSUER)
              .audience(List.of(AUDIENCE))
              .subject(sub)
              .expirationTime(Date.from(Instant.now().plusSeconds(TOKEN_TTL_SECONDS)))
              .issueTime(Date.from(Instant.now()))
              .claim("tenant", TENANT_CODE);
      if (name != null) {
        claims.claim("name", name);
      }
      if (roles != null) {
        claims.claim("roles", roles);
      }
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.EdDSA).keyID(KID).build(), claims.build());
      jwt.sign(new Ed25519Signer(SIGNING_KEY));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new InternalErrorException(
          SystemErrorCode.INTERNAL_ERROR,
          "[kailash-test] failed to issue test token (Ed25519Signer)",
          e);
    }
  }

  public static String jwksJson() {
    return new JWKSet(SIGNING_KEY.toPublicJWK()).toString();
  }

  public static String jwksUrl() {
    HttpServer server = JWKS_SERVER.get();
    if (server == null) {
      startJwksServer();
      server = JWKS_SERVER.get();
    }
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/jwks";
  }

  public static String directoryBaseUrl() {
    HttpServer server = DIRECTORY_SERVER.get();
    if (server == null) {
      startDirectoryServer();
      server = DIRECTORY_SERVER.get();
    }
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  private static void startJwksServer() {
    HttpServer created = createDaemonServer("kailash-it-jwks-mock");
    created.createContext(
        "/jwks",
        exchange -> {
          if ("GET".equals(exchange.getRequestMethod())) {
            byte[] bytes = jwksJson().getBytes(StandardCharsets.UTF_8);
            exchange
                .getResponseHeaders()
                .set("Content-Type", "application/jwk-set+json; charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(bytes);
            }
          } else {
            respond(exchange, 405, "method not allowed");
          }
        });
    if (!JWKS_SERVER.compareAndSet(null, created)) {
      created.stop(0);
      return;
    }
    created.start();
  }

  private static void startDirectoryServer() {
    HttpServer created = createDaemonServer("kailash-it-iam-mock");
    created.createContext(
        "/api/iam/tenants/" + TENANT_CODE + "/users",
        exchange -> {
          String auth = exchange.getRequestHeaders().getFirst("Authorization");
          if ("GET".equals(exchange.getRequestMethod())) {
            if (("Bearer " + IAM_TOKEN).equals(auth)) {
              respond(exchange, 200, DIRECTORY_JSON);
            } else {
              respond(exchange, 401, "{\"code\":\"AUTH-1001\"}");
            }
          } else {
            respond(exchange, 405, "method not allowed");
          }
        });
    if (!DIRECTORY_SERVER.compareAndSet(null, created)) {
      created.stop(0);
      return;
    }
    created.start();
  }

  private static HttpServer createDaemonServer(String threadName) {
    try {

      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.setExecutor(
          task -> {
            Thread worker = new Thread(task, threadName);
            worker.setDaemon(true);
            worker.start();
          });
      return server;
    } catch (IOException e) {
      throw new InternalErrorException(
          SystemErrorCode.IO_ERROR,
          "[kailash-test] failed to start mock HttpServer: " + threadName,
          e);
    }
  }

  private static void stopQuietly(HttpServer server) {
    if (server != null) {
      server.stop(0);
    }
  }

  private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
      throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    if (status == 200) {
      exchange.getResponseHeaders().set("Content-Type", "application/json");
    }
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }

  private static OctetKeyPair generateKey(String kid) {
    try {
      return new OctetKeyPairGenerator(Curve.Ed25519).keyID(kid).generate();
    } catch (JOSEException e) {
      throw new InternalErrorException(
          SystemErrorCode.INTERNAL_ERROR,
          "[kailash-test] failed to generate test Ed25519 keypair",
          e);
    }
  }
}
