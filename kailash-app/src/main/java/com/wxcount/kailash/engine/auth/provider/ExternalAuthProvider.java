/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.provider;

import com.nimbusds.jwt.JWTClaimsSet;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.external.ExternalRoleMapper;
import com.wxcount.kailash.engine.auth.external.JwksVerifier;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.text.ParseException;
import java.util.List;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "kailash.auth.mode", havingValue = "external")
public class ExternalAuthProvider implements AuthProvider {

  private static final String NAME_CLAIM = "name";

  private static final String ROLES_CLAIM = "roles";

  private final JwksVerifier jwksVerifier;

  private final Set<String> rootRoles;

  private final Set<String> agentRoles;

  private final Set<String> agentUsers;

  private final String tenantClaim;

  private final TenantRegistryService tenantRegistry;

  public ExternalAuthProvider(
      JwksVerifier jwksVerifier,
      AuthProperties authProperties,
      TenantRegistryService tenantRegistry) {
    this.jwksVerifier = jwksVerifier;
    this.rootRoles = Set.copyOf(authProperties.getExternal().getRootRoles());
    this.agentRoles = Set.copyOf(authProperties.getExternal().getAgentRoles());
    this.agentUsers = Set.copyOf(authProperties.getExternal().getAgentUsers());
    this.tenantClaim = authProperties.getExternal().getTenantClaim();
    this.tenantRegistry = tenantRegistry;
  }

  @Override
  public String wwwAuthenticateChallenge() {
    return "Bearer realm=\"kailash\"";
  }

  @Override
  public AuthContext.CurrentUser authenticate(HttpServletRequest request) {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header == null || !header.startsWith("Bearer ")) {

      log.warn(
          "[auth-external] non-Bearer channel rejected: hasHeader={}, scheme={}, path={}",
          header != null,
          schemeOf(header),
          request.getRequestURI());
      throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
    }
    JWTClaimsSet claims = jwksVerifier.verify(header.substring("Bearer ".length()));
    String sub = claims.getSubject();
    if (sub == null || sub.isBlank()) {

      log.warn("[auth-external] token missing sub (identity anchor): iss={}", claims.getIssuer());
      throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
    }
    String username = displayNameOrSub(claims, sub);
    AuthContext.CurrentUser current =
        new AuthContext.CurrentUser(
            sub, username, mapRole(claims, sub), resolveTenantId(claims, sub));
    request.setAttribute(CHANNEL_ATTRIBUTE, CHANNEL_BEARER);
    if (log.isDebugEnabled()) {
      log.debug(
          "[auth-external] authenticated: sub={}, username={}, role={}, tenantId={}",
          sub,
          username,
          current.role(),
          current.tenantId());
    }
    return current;
  }

  private static String displayNameOrSub(JWTClaimsSet claims, String sub) {
    String name;
    try {
      name = claims.getStringClaim(NAME_CLAIM);
    } catch (ParseException e) {

      return sub;
    }
    return name == null || name.isBlank() ? sub : name;
  }

  private UserRole mapRole(JWTClaimsSet claims, String sub) {
    Object raw = claims.getClaim(ROLES_CLAIM);
    List<String> roles =
        raw instanceof List<?> list
            ? list.stream().filter(String.class::isInstance).map(String.class::cast).toList()
            : List.of();
    return ExternalRoleMapper.mapRole(roles, sub, rootRoles, agentRoles, agentUsers);
  }

  private String resolveTenantId(JWTClaimsSet claims, String sub) {
    String value;
    try {
      value = claims.getStringClaim(tenantClaim);
    } catch (ParseException e) {

      log.warn(
          "[auth-external] tenant claim is not a string, rejecting (fail-closed): sub={}, claim={}",
          sub,
          tenantClaim);
      throw new ForbiddenException(
          AuthErrorCode.FORBIDDEN, "tenant claim is not verifiable against the tenant registry");
    }
    if (value == null || value.isBlank()) {

      return TenantRegistryService.DEFAULT_TENANT_ID;
    }
    if (!tenantRegistry.isRegistered(value)) {
      log.warn(
          "[auth-external] tenant claim references unregistered tenant, rejecting (fail-closed):"
              + " sub={}, tenantId={}",
          sub,
          value);
      throw new ForbiddenException(
          AuthErrorCode.FORBIDDEN, "tenant claim references unregistered tenant (fail-closed)");
    }
    return value;
  }

  private static String schemeOf(String header) {
    if (header == null) {
      return "-";
    }
    int space = header.indexOf(' ');
    return space < 0 ? "unparsed" : header.substring(0, space);
  }
}
