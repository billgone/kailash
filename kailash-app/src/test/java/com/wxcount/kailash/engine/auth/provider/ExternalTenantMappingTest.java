/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.provider;

import com.nimbusds.jwt.JWTClaimsSet;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.external.JwksVerifier;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("ExternalAuthProvider: tenant claim mapping matrix + fail-closed trust boundary")
class ExternalTenantMappingTest {

  private static final String ISSUER = "https://iam.example.test";

  private static final String SUB = "ut-sub-123456789012345678";

  private static final String DEFAULT_CLAIM = "kailash_tenant";

  private static JwksVerifier verifierReturning(JWTClaimsSet claims) {
    JwksVerifier verifier = mock(JwksVerifier.class);
    when(verifier.verify(anyString())).thenReturn(claims);
    return verifier;
  }

  private static TenantRegistryService registryOf(String... registered) {
    TenantRegistryService registry = mock(TenantRegistryService.class);
    when(registry.isRegistered(anyString()))
        .thenAnswer(inv -> List.of(registered).contains(inv.getArgument(0, String.class)));
    return registry;
  }

  private static ExternalAuthProvider provider(
      JwksVerifier verifier, TenantRegistryService registry, String tenantClaimKey) {
    AuthProperties props = new AuthProperties();
    if (tenantClaimKey != null) {
      props.getExternal().setTenantClaim(tenantClaimKey);
    }
    return new ExternalAuthProvider(verifier, props, registry);
  }

  private static MockHttpServletRequest bearerRequest(String token) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRequestURI("/api/slots");
    request.addHeader("Authorization", "Bearer " + token);
    return request;
  }

  private static JWTClaimsSet.Builder claims(String sub) {
    JWTClaimsSet.Builder builder =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .expirationTime(Date.from(Instant.now().plusSeconds(600)));
    if (sub != null) {
      builder.subject(sub);
    }
    return builder;
  }

  @Test
  @DisplayName("registered tenant claim -> CurrentUser.tenantId=that tenant (role=USER)")
  void registeredTenantClaim_carriesIntoCurrentUser() {
    JwksVerifier verifier =
        verifierReturning(
            claims(SUB).claim(DEFAULT_CLAIM, "tenant-a").claim("roles", List.of("X")).build());
    AuthContext.CurrentUser current =
        provider(verifier, registryOf("tenant-a"), null).authenticate(bearerRequest("jwt-1"));
    assertEquals("tenant-a", current.tenantId());
    assertEquals(UserRole.USER, current.role());
  }

  @Test
  @DisplayName(
      "no tenant claim (iam machine-flow token shape) -> default tenant (same degradation as"
          + " 'no roles -> USER')")
  void missingClaim_defaultsToDefaultTenant() {
    JwksVerifier verifier = verifierReturning(claims(SUB).claim("roles", List.of("X")).build());
    AuthContext.CurrentUser current =
        provider(verifier, registryOf("tenant-a"), null).authenticate(bearerRequest("jwt-1"));
    assertEquals(TenantRegistryService.DEFAULT_TENANT_ID, current.tenantId());
  }

  @Test
  @DisplayName("blank claim value treated as not provided -> default tenant (machine-flow same)")
  void blankClaimValue_treatedAsMissing() {
    JwksVerifier verifier = verifierReturning(claims(SUB).claim(DEFAULT_CLAIM, "  ").build());
    AuthContext.CurrentUser current =
        provider(verifier, registryOf("tenant-a"), null).authenticate(bearerRequest("jwt-1"));
    assertEquals(TenantRegistryService.DEFAULT_TENANT_ID, current.tenantId());
  }

  @Test
  @DisplayName(
      "forged unregistered tenant claim -> 403 fail-closed (no default fallback, no implicit tenant creation)")
  void unregisteredTenantClaim_failClosed403() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim(DEFAULT_CLAIM, "tenant-ghost").build());
    ForbiddenException ex =
        assertThrows(
            ForbiddenException.class,
            () ->
                provider(verifier, registryOf("tenant-a"), null)
                    .authenticate(bearerRequest("jwt-1")));
    assertEquals(403, ex.getErrorCode().httpStatus());
    assertEquals("AUTH-1004", ex.getErrorCode().code());
  }

  @Test
  @DisplayName(
      "ROOT token with a registered tenant claim still maps it (claim channel is independent of role)")
  void rootRoleWithRegisteredClaim_tenantStillMapped() {
    JwksVerifier verifier =
        verifierReturning(
            claims(SUB)
                .claim(DEFAULT_CLAIM, "tenant-a")
                .claim("roles", List.of("KAILASH_ROOT"))
                .build());
    AuthContext.CurrentUser current =
        provider(verifier, registryOf("tenant-a"), null).authenticate(bearerRequest("jwt-1"));
    assertEquals(UserRole.ROOT, current.role());
    assertEquals("tenant-a", current.tenantId());
  }

  @Test
  @DisplayName(
      "ROOT token carrying an unregistered tenant claim also gets 403 (fail-closed, no role exemption)")
  void rootRoleWithUnregisteredClaim_failClosed() {
    JwksVerifier verifier =
        verifierReturning(
            claims(SUB)
                .claim(DEFAULT_CLAIM, "tenant-ghost")
                .claim("roles", List.of("KAILASH_ROOT"))
                .build());
    assertThrows(
        ForbiddenException.class,
        () ->
            provider(verifier, registryOf("tenant-a"), null).authenticate(bearerRequest("jwt-1")));
  }

  @Test
  @DisplayName(
      "non-string claim value (a number) treated as unverifiable -> 403 (no silent default fallback)")
  void nonStringClaimValue_failClosed() {
    JwksVerifier verifier = verifierReturning(claims(SUB).claim(DEFAULT_CLAIM, 42).build());
    assertThrows(
        ForbiddenException.class,
        () ->
            provider(verifier, registryOf("tenant-a"), null).authenticate(bearerRequest("jwt-1")));
  }

  @Test
  @DisplayName(
      "tenant-claim config key takes effect: after configuring org_tenant it reads from that key; the default key's claim is not consumed")
  void customTenantClaimKey_wins() {
    JwksVerifier verifier =
        verifierReturning(
            claims(SUB).claim(DEFAULT_CLAIM, "tenant-a").claim("org_tenant", "tenant-b").build());
    AuthContext.CurrentUser current =
        provider(verifier, registryOf("tenant-a", "tenant-b"), "org_tenant")
            .authenticate(bearerRequest("jwt-1"));
    assertEquals("tenant-b", current.tenantId());
  }
}
