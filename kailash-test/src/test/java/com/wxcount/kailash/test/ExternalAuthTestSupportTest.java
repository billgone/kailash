/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalAuthTestSupportTest {

  @Test
  void signToken_parsesWithContractClaims() throws Exception {
    String token = ExternalAuthTestSupport.signToken("sub-1", "Zhang San", List.of("KB_VIEWER"));
    SignedJWT jwt = SignedJWT.parse(token);
    assertEquals(JWSAlgorithm.EdDSA, jwt.getHeader().getAlgorithm(), "algorithm should be EdDSA");
    assertEquals(
        ExternalAuthTestSupport.KID, jwt.getHeader().getKeyID(), "kid should match the JWKS key");
    JWTClaimsSet claims = jwt.getJWTClaimsSet();
    assertEquals(
        ExternalAuthTestSupport.ISSUER, claims.getIssuer(), "iss should be the test issuer");
    assertEquals(
        List.of(ExternalAuthTestSupport.AUDIENCE),
        claims.getAudience(),
        "aud should be the configured test audience");
    assertEquals("sub-1", claims.getSubject(), "sub should be the passed-in user id");
    assertEquals(
        "Zhang San", claims.getStringClaim("name"), "name claim should be the passed-in name");
    assertEquals(
        List.of("KB_VIEWER"),
        claims.getStringListClaim("roles"),
        "roles claim should be the passed-in permission codes");
    assertEquals(
        ExternalAuthTestSupport.TENANT_CODE,
        claims.getStringClaim("tenant"),
        "tenant claim should be the test tenant");
    assertNotNull(
        claims.getExpirationTime(),
        "exp must be present (the engine verifier rejects tokens without exp)");
    assertTrue(
        claims.getExpirationTime().toInstant().isAfter(java.time.Instant.now()),
        "exp should be in the future (consumed immediately within the IT)");
  }

  @Test
  void signToken_nullOptionalClaims_omitted() throws Exception {
    String token = ExternalAuthTestSupport.signToken("sub-2", null, null);
    JWTClaimsSet claims = SignedJWT.parse(token).getJWTClaimsSet();
    assertNull(claims.getStringClaim("name"), "name must not appear when not passed");
    assertNull(claims.getStringClaim("roles"), "roles must not appear when not passed");
  }

  @Test
  void presetTokens_carryExpectedIdentities() throws Exception {
    JWTClaimsSet user = SignedJWT.parse(ExternalAuthTestSupport.userToken()).getJWTClaimsSet();
    assertEquals(
        ExternalAuthTestSupport.USER_SUB, user.getSubject(), "userToken sub = zhangsan id");
    assertEquals(
        List.of("KB_VIEWER"),
        user.getStringListClaim("roles"),
        "userToken roles carry no ROOT code");

    JWTClaimsSet root = SignedJWT.parse(ExternalAuthTestSupport.rootToken()).getJWTClaimsSet();
    assertEquals(ExternalAuthTestSupport.ROOT_SUB, root.getSubject(), "rootToken sub = ROOT id");
    assertEquals(
        List.of("KAILASH_ROOT"),
        root.getStringListClaim("roles"),
        "rootToken roles carry the ROOT mapping code");
  }

  @Test
  void jwksJson_publicEd25519KeyWithKid() throws Exception {
    JWKSet set = JWKSet.parse(ExternalAuthTestSupport.jwksJson());
    assertEquals(1, set.getKeys().size(), "test JWKS should contain a single key");
    OctetKeyPair key = (OctetKeyPair) set.getKeys().getFirst();
    assertEquals(
        ExternalAuthTestSupport.KID, key.getKeyID(), "kid should match the token header kid");
    assertTrue(!key.isPrivate(), "JWKS should expose only the public key (no private d)");
    assertEquals("Ed25519", key.getCurve().getName(), "curve should be Ed25519");
  }

  @Test
  void jwksMock_servesPublicKeySet() throws Exception {
    HttpClient client = HttpClient.newHttpClient();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(ExternalAuthTestSupport.jwksUrl())).GET().build();
    HttpResponse<String> resp = client.send(request, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, resp.statusCode(), "JWKS mock should respond 200");
    assertTrue(
        resp.headers().firstValue("Content-Type").orElse("").startsWith("application/jwk-set+json"),
        "Content-Type should be jwk-set+json (matching real IdP JWKS endpoint shape)");
    JWKSet set = JWKSet.parse(resp.body());
    OctetKeyPair key = (OctetKeyPair) set.getKeys().getFirst();
    assertEquals(
        ExternalAuthTestSupport.KID,
        key.getKeyID(),
        "kid should match the test token's header kid");
    assertTrue(!key.isPrivate(), "endpoint should expose only the public key");
  }

  @Test
  void directoryMock_bearerContract() throws Exception {
    String base = ExternalAuthTestSupport.directoryBaseUrl();
    HttpClient client = HttpClient.newHttpClient();

    HttpRequest ok =
        HttpRequest.newBuilder(
                URI.create(
                    base + "/api/iam/tenants/" + ExternalAuthTestSupport.TENANT_CODE + "/users"))
            .header("Authorization", "Bearer " + ExternalAuthTestSupport.IAM_TOKEN)
            .GET()
            .build();
    HttpResponse<String> okResp = client.send(ok, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, okResp.statusCode(), "correct service credentials should get 200");
    assertTrue(
        okResp.body().contains("\"username\":\"zhangsan\""),
        "responds with the directory fixture (zhangsan)");

    HttpRequest bad =
        HttpRequest.newBuilder(
                URI.create(
                    base + "/api/iam/tenants/" + ExternalAuthTestSupport.TENANT_CODE + "/users"))
            .header("Authorization", "Bearer wrong-token")
            .GET()
            .build();
    HttpResponse<String> badResp = client.send(bad, HttpResponse.BodyHandlers.ofString());
    assertEquals(401, badResp.statusCode(), "wrong service credentials should get 401");
  }
}
