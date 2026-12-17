/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties(prefix = "kailash.cdp-relay.remote")
public class RelayRemoteProperties {

  private static final String PROPERTY_PREFIX = "kailash.cdp-relay.remote.";

  private String controlPlaneUrl;
  private String controlPlaneToken;
  private String controlPlaneUsername;
  private String controlPlanePassword;
  private Duration alivePollInterval = Duration.ofSeconds(30);
  private Duration expirySweepInterval = Duration.ofSeconds(5);
  private Duration controlPlaneTimeout = Duration.ofSeconds(5);

  public String getControlPlaneUrl() {
    return controlPlaneUrl;
  }

  public void setControlPlaneUrl(String controlPlaneUrl) {
    this.controlPlaneUrl = controlPlaneUrl;
  }

  public String getControlPlaneToken() {
    return controlPlaneToken;
  }

  public void setControlPlaneToken(String controlPlaneToken) {
    this.controlPlaneToken = controlPlaneToken;
  }

  public String getControlPlaneUsername() {
    return controlPlaneUsername;
  }

  public void setControlPlaneUsername(String controlPlaneUsername) {
    this.controlPlaneUsername = controlPlaneUsername;
  }

  public String getControlPlanePassword() {
    return controlPlanePassword;
  }

  public void setControlPlanePassword(String controlPlanePassword) {
    this.controlPlanePassword = controlPlanePassword;
  }

  public Duration getAlivePollInterval() {
    return alivePollInterval;
  }

  public void setAlivePollInterval(Duration alivePollInterval) {
    this.alivePollInterval = alivePollInterval;
  }

  public Duration getExpirySweepInterval() {
    return expirySweepInterval;
  }

  public void setExpirySweepInterval(Duration expirySweepInterval) {
    this.expirySweepInterval = expirySweepInterval;
  }

  public Duration getControlPlaneTimeout() {
    return controlPlaneTimeout;
  }

  public void setControlPlaneTimeout(Duration controlPlaneTimeout) {
    this.controlPlaneTimeout = controlPlaneTimeout;
  }

  @PostConstruct
  public void validate() {
    requireText("control-plane-url", controlPlaneUrl);
    if (!StringUtils.hasText(controlPlaneToken)) {
      if (!StringUtils.hasText(controlPlaneUsername)
          && !StringUtils.hasText(controlPlanePassword)) {
        requireText("control-plane-token", controlPlaneToken);
      }
      requireText("control-plane-username", controlPlaneUsername);
      requireText("control-plane-password", controlPlanePassword);
    }
    requirePositive("alive-poll-interval", alivePollInterval);
    requirePositive("expiry-sweep-interval", expirySweepInterval);
    requirePositive("control-plane-timeout", controlPlaneTimeout);
  }

  private static void requireText(String name, String value) {
    if (!StringUtils.hasText(value)) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR, PROPERTY_PREFIX + name + " must not be blank");
    }
  }

  private static void requirePositive(String name, Duration value) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          PROPERTY_PREFIX + name + " must be positive, got: " + value);
    }
  }
}
