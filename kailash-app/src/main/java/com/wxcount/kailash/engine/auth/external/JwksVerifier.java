/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.external;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.crypto.Ed25519Verifier;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.KeyType;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.jwk.source.DefaultJWKSetCache;
import com.nimbusds.jose.jwk.source.JWKSetCache;
import com.nimbusds.jose.jwk.source.RemoteJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "kailash.auth.mode", havingValue = "external")
public class JwksVerifier {

  private static final long JWKS_CACHE_MINUTES = 15;

  private static final int JWKS_CONNECT_TIMEOUT_MS = 5_000;

  private static final int JWKS_READ_TIMEOUT_MS = 10_000;

  private static final Duration CLOCK_SKEW_TOLERANCE = Duration.ofSeconds(60);

  private static final JWKSelector ALL_KEYS = new JWKSelector(new JWKMatcher.Builder().build());

  private final String expectedIssuer;

  private final String expectedAudience;

  private final RemoteJWKSet<SecurityContext> jwkSource;

  public JwksVerifier(AuthProperties authProperties) {
    this.expectedIssuer = authProperties.getExternal().getIssuer();
    this.expectedAudience = authProperties.getExternal().getAudience();
    URL jwksUrl;
    try {
      jwksUrl = URI.create(authProperties.getExternal().getJwksUrl()).toURL();
    } catch (IllegalArgumentException | MalformedURLException e) {

      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.auth.external.jwks-url is not a valid URL: "
              + authProperties.getExternal().getJwksUrl(),
          e);
    }

    JWKSetCache cache =
        new DefaultJWKSetCache(JWKS_CACHE_MINUTES, JWKS_CACHE_MINUTES, TimeUnit.MINUTES);
    this.jwkSource =
        new RemoteJWKSet<>(
            jwksUrl,
            new DefaultResourceRetriever(JWKS_CONNECT_TIMEOUT_MS, JWKS_READ_TIMEOUT_MS),
            cache);
  }

  public JWTClaimsSet verify(String token) {
    SignedJWT parsed;
    try {
      parsed = SignedJWT.parse(token);
    } catch (ParseException e) {
      throw unauthorized("malformed-jwt: " + e.getMessage());
    }
    if (!JWSAlgorithm.EdDSA.equals(parsed.getHeader().getAlgorithm())) {
      throw unauthorized("alg-not-eddsa: " + parsed.getHeader().getAlgorithm());
    }
    verifySignature(parsed);
    JWTClaimsSet claims;
    try {
      claims = parsed.getJWTClaimsSet();
    } catch (ParseException e) {
      throw unauthorized("malformed-claims: " + e.getMessage());
    }
    if (!expectedIssuer.equals(claims.getIssuer())) {
      throw unauthorized(
          "issuer-mismatch: expected=" + expectedIssuer + " got=" + claims.getIssuer());
    }
    if (claims.getAudience() == null || !claims.getAudience().contains(expectedAudience)) {
      throw unauthorized("audience-mismatch: expected=" + expectedAudience);
    }
    if (claims.getExpirationTime() == null) {
      throw unauthorized("missing-exp: sub=" + claims.getSubject());
    }
    if (claims.getExpirationTime().toInstant().plus(CLOCK_SKEW_TOLERANCE).isBefore(Instant.now())) {
      throw unauthorized(
          "expired: exp=" + claims.getExpirationTime().toInstant() + " sub=" + claims.getSubject());
    }
    return claims;
  }

  private void verifySignature(SignedJWT parsed) {
    List<JWK> keys;
    try {
      keys = jwkSource.get(ALL_KEYS, null);
    } catch (KeySourceException e) {

      log.warn(
          "[auth-external] JWKS source unreachable, rejecting as unauthenticated: url={}, cause={}",
          jwkSource.getJWKSetURL(),
          e.getMessage());
      throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
    }
    String kid = parsed.getHeader().getKeyID();
    List<OctetKeyPair> candidates =
        keys.stream()
            .filter(k -> k.getKeyType() == KeyType.OKP)
            .filter(k -> k.getKeyUse() == null || k.getKeyUse() == KeyUse.SIGNATURE)
            .filter(k -> kid == null || kid.equals(k.getKeyID()))
            .map(
                k -> {

                  OctetKeyPair okp = (OctetKeyPair) k;
                  return okp.isPrivate() ? okp.toPublicJWK() : okp;
                })
            .toList();
    boolean verified = false;
    try {
      for (OctetKeyPair key : candidates) {
        if (parsed.verify(new Ed25519Verifier(key))) {
          verified = true;
          break;
        }
      }
    } catch (JOSEException e) {
      throw unauthorized("signature-verification-error: " + e.getMessage());
    }
    if (!verified) {
      throw unauthorized("bad-signature: kid=" + kid + " candidateKeys=" + candidates.size());
    }
  }

  private static UnauthorizedException unauthorized(String reason) {
    log.warn("[auth-external] token rejected: reason={}", reason);
    return new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
  }
}
