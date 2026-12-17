/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.external;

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
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName(
    "JwksVerifier: fine-grained EdDSA verification behavior (allowlist/skew/cache/source failures)")
class JwksVerifierTest {

  private static final String ISSUER = "https://iam.example.test";

  private static final String AUDIENCE = "tangka-user";

  private static final String KID = "ut-signing-key-1";

  private static final OctetKeyPair SIGNING_KEY = generateKey(KID);

  private static HttpServer jwksServer;

  private static final AtomicInteger JWKS_HITS = new AtomicInteger();

  @BeforeAll
  static void startJwksServer() throws Exception {
    String jwksJson = new JWKSet(SIGNING_KEY.toPublicJWK()).toString();
    jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    jwksServer.createContext(
        "/jwks",
        exchange -> {
          JWKS_HITS.incrementAndGet();
          byte[] body = jwksJson.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          try (var out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    jwksServer.start();
  }

  @AfterAll
  static void stopJwksServer() {
    if (jwksServer != null) {
      jwksServer.stop(0);
    }
  }

  private static JwksVerifier verifier() {
    AuthProperties props = new AuthProperties();
    props.getExternal().setIssuer(ISSUER);
    props.getExternal().setAudience(AUDIENCE);
    props.getExternal().setJwksUrl(jwksUrl());
    return new JwksVerifier(props);
  }

  private static String jwksUrl() {
    return "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/jwks";
  }

  @Test
  @DisplayName("valid EdDSA token -> returns claims (sub/iss passed through)")
  void validToken_returnsClaims() {
    JWTClaimsSet claims =
        verifier().verify(signToken(SUB(), ISSUER, Instant.now().plusSeconds(600)));
    assertEquals(SUB(), claims.getSubject());
    assertEquals(ISSUER, claims.getIssuer());
  }

  @Test
  @DisplayName(
      "two verifies fetch the JWKS source only once (zero repeat HTTP within the 15min cache)")
  void twoVerifies_singleJwksFetch() {
    JwksVerifier verifier = verifier();
    int hitsBefore = JWKS_HITS.get();
    assertNotNull(verifier.verify(signToken(SUB(), ISSUER, Instant.now().plusSeconds(600))));
    assertNotNull(
        verifier.verify(
            signToken("another-sub-1234567890ab", ISSUER, Instant.now().plusSeconds(600))));
    assertEquals(
        hitsBefore + 1,
        JWKS_HITS.get(),
        "the second token within the cache window must not hit the JWKS endpoint again");
  }

  @Test
  @DisplayName("exp expired 30s ago (within the 60s tolerance window) -> accepted")
  void recentlyExpired_withinSkewTolerance_accepted() {
    JWTClaimsSet claims =
        verifier().verify(signToken(SUB(), ISSUER, Instant.now().minusSeconds(30)));
    assertEquals(
        SUB(), claims.getSubject(), "a 30s skew is within the tolerance window and must pass");
  }

  @Test
  @DisplayName("exp expired 120s ago (beyond the tolerance window) -> 401")
  void longExpired_rejected() {
    JwksVerifier verifier = verifier();
    assertThrows(
        UnauthorizedException.class,
        () -> verifier.verify(signToken(SUB(), ISSUER, Instant.now().minusSeconds(120))));
  }

  @Test
  @DisplayName("missing exp claim -> 401 (a token without a lifecycle must not exist)")
  void missingExp_rejected() {
    JwksVerifier verifier = verifier();
    assertThrows(
        UnauthorizedException.class, () -> verifier.verify(signTokenWithoutExp(SUB(), ISSUER)));
  }

  @Test
  @DisplayName(
      "token with alg=HS256 (alg confusion attack surface) -> 401 (allowlist is EdDSA only)")
  void nonEddsaAlgorithm_rejected() {
    JwksVerifier verifier = verifier();

    String header = base64Url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
    String payload =
        base64Url("{\"iss\":\"" + ISSUER + "\",\"sub\":\"" + SUB() + "\",\"exp\":9999999999}");
    assertThrows(
        UnauthorizedException.class, () -> verifier.verify(header + "." + payload + ".c2ln"));
  }

  @Test
  @DisplayName(
      "unknown kid (attack surface outside the key-rotation window) -> 401 (no candidate key)")
  void unknownKid_rejected() {
    JwksVerifier verifier = verifier();
    OctetKeyPair rogue = generateKey(null);
    assertThrows(
        UnauthorizedException.class,
        () ->
            verifier.verify(
                signTokenWith(
                    rogue, "unknown-kid-99", SUB(), ISSUER, Instant.now().plusSeconds(600))));
  }

  @Test
  @DisplayName(
      "JWKS source unreachable (connection refused) -> 401 (no 500 escapes; source failures reject as unauthenticated)")
  void jwksSourceUnreachable_rejected() {
    AuthProperties props = new AuthProperties();
    props.getExternal().setIssuer(ISSUER);
    props.getExternal().setJwksUrl("http://127.0.0.1:1/jwks");
    JwksVerifier verifier = new JwksVerifier(props);
    assertThrows(
        UnauthorizedException.class,
        () -> verifier.verify(signToken(SUB(), ISSUER, Instant.now().plusSeconds(600))));
  }

  @Test
  @DisplayName("malformed token (not three segments) -> 401")
  void malformedToken_rejected() {
    JwksVerifier verifier = verifier();
    assertThrows(UnauthorizedException.class, () -> verifier.verify("not-a-jwt"));
  }

  @Test
  @DisplayName(
      "invalid jwks-url URL -> construction throws IEE (startup-time fail-fast with the config key name)")
  void invalidJwksUrl_failsFastAtConstruction() {
    AuthProperties props = new AuthProperties();
    props.getExternal().setIssuer(ISSUER);
    props.getExternal().setJwksUrl("not a url ://");
    InternalErrorException e =
        assertThrows(InternalErrorException.class, () -> new JwksVerifier(props));
    assertTrue(
        e.getMessage().contains("kailash.auth.external.jwks-url"),
        "error must contain the config key name: " + e.getMessage());
  }

  @Test
  @DisplayName("token without aud -> 401")
  void missingAudience_rejected() {
    assertThrows(
        UnauthorizedException.class,
        () ->
            verifier()
                .verify(
                    signTokenWithAudiences(SUB(), ISSUER, Instant.now().plusSeconds(600), null)));
  }

  @Test
  @DisplayName("token with a different aud -> 401")
  void wrongAudience_rejected() {
    assertThrows(
        UnauthorizedException.class,
        () ->
            verifier()
                .verify(
                    signTokenWithAudiences(
                        SUB(),
                        ISSUER,
                        Instant.now().plusSeconds(600),
                        List.of("another-service"))));
  }

  @Test
  @DisplayName("token aud list containing the configured audience -> accepted")
  void audienceListContainingExpectedValue_accepted() {
    JWTClaimsSet claims =
        verifier()
            .verify(
                signTokenWithAudiences(
                    SUB(),
                    ISSUER,
                    Instant.now().plusSeconds(600),
                    List.of("another-service", AUDIENCE)));
    assertEquals(SUB(), claims.getSubject());
    assertEquals(List.of("another-service", AUDIENCE), claims.getAudience());
  }

  private static String SUB() {
    return "ut-sub-123456789012345678";
  }

  private static String signToken(String sub, String issuer, Instant expiresAt) {
    return signTokenWith(SIGNING_KEY, KID, sub, issuer, expiresAt);
  }

  private static String signTokenWithAudiences(
      String sub, String issuer, Instant expiresAt, List<String> audiences) {
    try {
      JWTClaimsSet.Builder claims =
          new JWTClaimsSet.Builder()
              .subject(sub)
              .issuer(issuer)
              .expirationTime(Date.from(expiresAt))
              .issueTime(Date.from(Instant.now()));
      if (audiences != null) {
        claims.audience(audiences);
      }
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.EdDSA).keyID(KID).build(), claims.build());
      jwt.sign(new Ed25519Signer(SIGNING_KEY));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException("failed to issue test token", e);
    }
  }

  private static String signTokenWith(
      OctetKeyPair key, String kid, String sub, String issuer, Instant expiresAt) {
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.EdDSA).keyID(kid).build(),
              new JWTClaimsSet.Builder()
                  .subject(sub)
                  .issuer(issuer)
                  .audience(AUDIENCE)
                  .expirationTime(Date.from(expiresAt))
                  .issueTime(Date.from(Instant.now()))
                  .build());
      jwt.sign(new Ed25519Signer(key));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException("failed to issue test token", e);
    }
  }

  private static String signTokenWithoutExp(String sub, String issuer) {
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.EdDSA).keyID(KID).build(),
              new JWTClaimsSet.Builder().subject(sub).issuer(issuer).audience(AUDIENCE).build());
      jwt.sign(new Ed25519Signer(SIGNING_KEY));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException("failed to issue test token", e);
    }
  }

  private static OctetKeyPair generateKey(String kid) {
    try {
      OctetKeyPairGenerator generator = new OctetKeyPairGenerator(Curve.Ed25519);
      return kid == null ? generator.generate() : generator.keyID(kid).generate();
    } catch (JOSEException e) {
      throw new IllegalStateException("failed to generate test keypair", e);
    }
  }

  private static String base64Url(String json) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }
}
