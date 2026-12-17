/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.provider;

import com.nimbusds.jwt.JWTClaimsSet;
import com.wxcount.common.exception.UnauthorizedException;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DisplayName(
    "ExternalAuthProvider: claims mapping matrix + non-Bearer rejection (local credential path closed)")
class ExternalAuthProviderTest {

  private static final String ISSUER = "https://iam.example.test";

  private static final String SUB = "ut-sub-123456789012345678";

  private static final String RELAY_SUB = "ut-relay-sub-1234567890";

  private static JwksVerifier verifierReturning(JWTClaimsSet claims) {
    JwksVerifier verifier = mock(JwksVerifier.class);
    when(verifier.verify(anyString())).thenReturn(claims);
    return verifier;
  }

  private static ExternalAuthProvider provider(JwksVerifier verifier, String... rootRoles) {
    AuthProperties props = new AuthProperties();
    if (rootRoles.length > 0) {
      props.getExternal().setRootRoles(List.of(rootRoles));
    }

    return new ExternalAuthProvider(verifier, props, mock(TenantRegistryService.class));
  }

  private static ExternalAuthProvider providerWithAgentUsers(
      JwksVerifier verifier, String... agentUsers) {
    AuthProperties props = new AuthProperties();
    props.getExternal().setAgentUsers(List.of(agentUsers));
    return new ExternalAuthProvider(verifier, props, mock(TenantRegistryService.class));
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
  @DisplayName("name/roles both present -> userId=sub, username=name, role=USER + channel=BEARER")
  void nameAndRoles_mapsToCurrentUser() {
    JwksVerifier verifier =
        verifierReturning(
            claims(SUB).claim("name", "Zhang San").claim("roles", List.of("KB_VIEWER")).build());
    AuthContext.CurrentUser current = provider(verifier).authenticate(bearerRequest("jwt-1"));
    assertEquals(SUB, current.userId());
    assertEquals("Zhang San", current.username());
    assertEquals(UserRole.USER, current.role());
  }

  @Test
  @DisplayName("no name claim -> username falls back to sub")
  void missingName_fallsBackToSub() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim("roles", List.of("KB_VIEWER")).build());
    assertEquals(SUB, provider(verifier).authenticate(bearerRequest("jwt-1")).username());
  }

  @Test
  @DisplayName("blank name -> username falls back to sub")
  void blankName_fallsBackToSub() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim("name", "  ").claim("roles", List.of("X")).build());
    assertEquals(SUB, provider(verifier).authenticate(bearerRequest("jwt-1")).username());
  }

  @Test
  @DisplayName(
      "non-string name claim (a number) -> username falls back to sub (a malformed display name does not reject authentication)")
  void nonStringName_fallsBackToSub() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim("name", 42).claim("roles", List.of("X")).build());
    assertEquals(SUB, provider(verifier).authenticate(bearerRequest("jwt-1")).username());
  }

  @Test
  @DisplayName("ROOT role wins over both AGENT role and allowlisted subject")
  void defaultRootRole_mapsToRoot() {
    JwksVerifier verifier =
        verifierReturning(
            claims(RELAY_SUB).claim("roles", List.of("KAILASH_ROOT", "KAILASH_AGENT")).build());
    assertEquals(
        UserRole.ROOT,
        providerWithAgentUsers(verifier, RELAY_SUB).authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName("roles containing a custom mapping code (configurable root-roles) -> ROOT")
  void customRootRole_mapsToRoot() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim("roles", List.of("PLATFORM_ADMIN")).build());
    assertEquals(
        UserRole.ROOT,
        provider(verifier, "PLATFORM_ADMIN").authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName("dedicated agent role KAILASH_AGENT -> AGENT (legacy role channel restored)")
  void dedicatedAgentRole_mapsToAgent() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim("roles", List.of("KAILASH_AGENT")).build());
    assertEquals(UserRole.AGENT, provider(verifier).authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName("shared IAM_TEAM_VIEW permission without subject allowlist -> USER")
  void sharedPermissionWithoutAllowlist_mapsToUser() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim("roles", List.of("IAM_TEAM_VIEW")).build());
    assertEquals(UserRole.USER, provider(verifier).authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName("allowlisted relay subject -> AGENT (exact sub match)")
  void allowlistedSubject_mapsToAgent() {
    JwksVerifier verifier =
        verifierReturning(claims(RELAY_SUB).claim("roles", List.of("IAM_TEAM_VIEW")).build());
    assertEquals(
        UserRole.AGENT,
        providerWithAgentUsers(verifier, RELAY_SUB).authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName("different subject with the same shared permission -> USER")
  void unlistedSubjectWithSharedPermission_mapsToUser() {
    JwksVerifier verifier =
        verifierReturning(claims(SUB).claim("roles", List.of("IAM_TEAM_VIEW")).build());
    assertEquals(
        UserRole.USER,
        providerWithAgentUsers(verifier, RELAY_SUB).authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName("subject matching is case-sensitive: differently cased relay sub -> USER")
  void subjectMatchIsCaseSensitive() {
    JwksVerifier verifier =
        verifierReturning(
            claims("UT-RELAY-SUB-1234567890").claim("roles", List.of("IAM_TEAM_VIEW")).build());
    assertEquals(
        UserRole.USER,
        providerWithAgentUsers(verifier, RELAY_SUB).authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName("roles missing (iam machine-flow token shape) -> USER (unprivileged semantics)")
  void missingRoles_mapsToUser() {
    JwksVerifier verifier = verifierReturning(claims(SUB).build());
    assertEquals(UserRole.USER, provider(verifier).authenticate(bearerRequest("jwt-1")).role());
  }

  @Test
  @DisplayName(
      "roles not an array (a single string) -> USER (a malformed authorization element is treated as unprivileged, not rejected)")
  void nonArrayRoles_mapsToUser() {
    JwksVerifier verifier = verifierReturning(claims(SUB).claim("roles", "KAILASH_ROOT").build());
    assertEquals(
        UserRole.USER,
        provider(verifier).authenticate(bearerRequest("jwt-1")).role(),
        "a single-string roles is not the contract shape and is not treated as containing a mapping code");
  }

  @Test
  @DisplayName(
      "authentication success stamps channel=BEARER (the channel marker read by the logout endpoint)")
  void authenticate_setsBearerChannelAttribute() {
    JwksVerifier verifier = verifierReturning(claims(SUB).claim("roles", List.of("X")).build());
    MockHttpServletRequest request = bearerRequest("jwt-1");
    provider(verifier).authenticate(request);
    assertEquals(AuthProvider.CHANNEL_BEARER, request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE));
  }

  @Test
  @DisplayName("missing sub (signature verifies but no identity anchor) -> 401")
  void missingSub_rejected() {
    JwksVerifier verifier = verifierReturning(claims(null).claim("roles", List.of("X")).build());
    assertThrows(
        UnauthorizedException.class, () -> provider(verifier).authenticate(bearerRequest("jwt-1")));
  }

  @Test
  @DisplayName(
      "Basic header (regardless of credential validity) -> 401 and the verifier is never called (local credential path closed)")
  void basicHeader_rejectedWithoutVerifierCall() {
    JwksVerifier verifier = mock(JwksVerifier.class);
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRequestURI("/api/slots");
    request.addHeader("Authorization", "Basic dXNlcjpwYXNz");
    assertThrows(UnauthorizedException.class, () -> provider(verifier).authenticate(request));
    verifyNoInteractions(verifier);
  }

  @Test
  @DisplayName(
      "?token= query (local-mode CDP fallback channel) -> 401 and the verifier is never called")
  void queryToken_rejectedWithoutVerifierCall() {
    JwksVerifier verifier = mock(JwksVerifier.class);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/categories");
    request.setQueryString("token=jwt-1");
    assertThrows(UnauthorizedException.class, () -> provider(verifier).authenticate(request));
    verifyNoInteractions(verifier);
  }

  @Test
  @DisplayName("no Authorization header -> 401 and the verifier is never called")
  void noHeader_rejectedWithoutVerifierCall() {
    JwksVerifier verifier = mock(JwksVerifier.class);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    assertThrows(UnauthorizedException.class, () -> provider(verifier).authenticate(request));
    verifyNoInteractions(verifier);
  }

  @Test
  @DisplayName(
      "bare credential header (no space, no scheme) -> 401 and the verifier is never called (the"
          + " scheme variable holds a placeholder, never the raw credential)")
  void bareCredentialHeader_rejectedWithoutVerifierCall() {
    JwksVerifier verifier = mock(JwksVerifier.class);
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRequestURI("/api/slots");
    request.addHeader("Authorization", "raw-credential-without-scheme");
    assertThrows(UnauthorizedException.class, () -> provider(verifier).authenticate(request));
    verifyNoInteractions(verifier);
  }
}
