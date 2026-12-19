/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

@Validated
@ExternalModeConfigured
@ConfigurationProperties(prefix = "kailash.auth")
public class AuthProperties {

  @DurationUnit(ChronoUnit.HOURS)
  private Duration tokenTtl = Duration.ofHours(12);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration scanInterval = Duration.ofSeconds(60);

  @NotBlank(message = "kailash.auth.root-password (env KAILASH_ROOT_PASSWORD) required")
  @Size(
      min = 12,
      message =
          "kailash.auth.root-password must be at least 12 characters — generate a strong random value")
  private String rootPassword;

  @Pattern(regexp = "local|external", message = "kailash.auth.mode must be local or external")
  private String mode = "local";

  private External external = new External();

  @Valid private BearerCache bearerCache = new BearerCache();

  public static class External {

    private String issuer;

    private String audience;

    private String jwksUrl;

    private String iamBaseUrl;

    private String iamToken;

    private String iamTenantCode;

    private List<String> rootRoles = List.of("KAILASH_ROOT");

    private List<String> agentRoles = List.of("KAILASH_AGENT");

    private List<String> agentUsers = List.of();

    private String webAuthority;

    private String tenantClaim = "kailash_tenant";

    public String getTenantClaim() {
      return tenantClaim;
    }

    public void setTenantClaim(String tenantClaim) {
      this.tenantClaim = tenantClaim;
    }

    public String getIssuer() {
      return issuer;
    }

    public void setIssuer(String issuer) {
      this.issuer = issuer;
    }

    public String getAudience() {
      return audience;
    }

    public void setAudience(String audience) {
      this.audience = audience;
    }

    public String getJwksUrl() {
      return jwksUrl;
    }

    public void setJwksUrl(String jwksUrl) {
      this.jwksUrl = jwksUrl;
    }

    public String getIamBaseUrl() {
      return iamBaseUrl;
    }

    public void setIamBaseUrl(String iamBaseUrl) {
      this.iamBaseUrl = iamBaseUrl;
    }

    public String getIamToken() {
      return iamToken;
    }

    public void setIamToken(String iamToken) {
      this.iamToken = iamToken;
    }

    public String getIamTenantCode() {
      return iamTenantCode;
    }

    public void setIamTenantCode(String iamTenantCode) {
      this.iamTenantCode = iamTenantCode;
    }

    public List<String> getRootRoles() {
      return rootRoles;
    }

    public void setRootRoles(List<String> rootRoles) {
      this.rootRoles = rootRoles;
    }

    public List<String> getAgentRoles() {
      return agentRoles;
    }

    public void setAgentRoles(List<String> agentRoles) {
      this.agentRoles = agentRoles;
    }

    public List<String> getAgentUsers() {
      return agentUsers;
    }

    public void setAgentUsers(List<String> agentUsers) {
      this.agentUsers = agentUsers;
    }

    public String getWebAuthority() {
      return webAuthority;
    }

    public void setWebAuthority(String webAuthority) {
      this.webAuthority = webAuthority;
    }
  }

  public static class BearerCache {

    private boolean enabled = true;

    @Positive(message = "kailash.auth.bearer-cache.maximum-size must be positive")
    private long maximumSize = 10_000;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public long getMaximumSize() {
      return maximumSize;
    }

    public void setMaximumSize(long maximumSize) {
      this.maximumSize = maximumSize;
    }
  }

  private boolean basicEnabled = true;

  @Positive(message = "kailash.auth.ip-failure-limit must be positive")
  private int ipFailureLimit = 30;

  public Duration getTokenTtl() {
    return tokenTtl;
  }

  public void setTokenTtl(Duration tokenTtl) {
    this.tokenTtl = tokenTtl;
  }

  public Duration getScanInterval() {
    return scanInterval;
  }

  public void setScanInterval(Duration scanInterval) {
    this.scanInterval = scanInterval;
  }

  public String getRootPassword() {
    return rootPassword;
  }

  public void setRootPassword(String rootPassword) {
    this.rootPassword = rootPassword;
  }

  public String getMode() {
    return mode;
  }

  public void setMode(String mode) {
    this.mode = mode;
  }

  public External getExternal() {
    return external;
  }

  public void setExternal(External external) {
    this.external = external;
  }

  public boolean isBasicEnabled() {
    return basicEnabled;
  }

  public void setBasicEnabled(boolean basicEnabled) {
    this.basicEnabled = basicEnabled;
  }

  public int getIpFailureLimit() {
    return ipFailureLimit;
  }

  public void setIpFailureLimit(int ipFailureLimit) {
    this.ipFailureLimit = ipFailureLimit;
  }

  public BearerCache getBearerCache() {
    return bearerCache;
  }

  public void setBearerCache(BearerCache bearerCache) {
    this.bearerCache = bearerCache;
  }
}
