/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelayapp;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.cdprelay.remote.DataplaneClient;
import com.wxcount.kailash.cdprelay.remote.RelayRemoteProperties;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.util.SdkVersions;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@Slf4j
public final class RelayVersionCheck implements ApplicationRunner {

  private final RelayRemoteProperties properties;
  private final DataplaneClient dataplaneClient;
  private final ClassLoader localSdkClassLoader;

  @SuppressWarnings("PMD.UseProperClassLoader")
  @Autowired
  public RelayVersionCheck(RelayRemoteProperties properties, DataplaneClient dataplaneClient) {
    this(properties, dataplaneClient, SlotSpec.class.getClassLoader());
  }

  RelayVersionCheck(
      RelayRemoteProperties properties,
      DataplaneClient dataplaneClient,
      ClassLoader localSdkClassLoader) {
    this.properties = properties;
    this.dataplaneClient = dataplaneClient;
    this.localSdkClassLoader = localSdkClassLoader;
  }

  @Override
  public void run(ApplicationArguments args) {
    List<CategoryInfo> categories = fetchCategories();
    Optional<String> localSdk = SdkVersions.currentSdkVersion(localSdkClassLoader);
    if (localSdk.isEmpty()) {
      log.warn(
          "[cdp-relay] kailash-sdk pom.properties is not readable (exploded classpath), skipping sdk version comparison");
      return;
    }
    String controlPlaneSdk =
        categories.stream()
            .map(CategoryInfo::sdkVersion)
            .filter(StringUtils::hasText)
            .findFirst()
            .orElseThrow(
                () ->
                    configError(
                        "control plane reported no sdkVersion; cannot verify cdp-relay compatibility"));
    reconcile(controlPlaneSdk, localSdk.get());
    log.info(
        "[cdp-relay] sdk major version matches control plane: controlPlaneSdk={}, localSdk={}",
        controlPlaneSdk,
        localSdk.get());
  }

  private List<CategoryInfo> fetchCategories() {
    try {
      return dataplaneClient.categories();
    } catch (BaseException e) {
      throw configError(
          "failed to query control plane sdk version from " + properties.getControlPlaneUrl(), e);
    }
  }

  static void reconcile(String controlPlaneSdk, String localSdk) {
    if (SdkVersions.majorOf(controlPlaneSdk) != SdkVersions.majorOf(localSdk)) {
      throw configError(
          "control plane sdk "
              + controlPlaneSdk
              + " and cdp-relay sdk "
              + localSdk
              + " have different major versions - incompatible");
    }
  }

  private static InternalErrorException configError(String message) {
    return new InternalErrorException(SystemErrorCode.CONFIGURATION_ERROR, message);
  }

  private static InternalErrorException configError(String message, Throwable cause) {
    return new InternalErrorException(SystemErrorCode.CONFIGURATION_ERROR, message, cause);
  }
}
