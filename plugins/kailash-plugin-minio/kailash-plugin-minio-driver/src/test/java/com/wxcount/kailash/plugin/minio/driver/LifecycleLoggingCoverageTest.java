/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.kailash.sdk.dto.ShellRequest;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

class LifecycleLoggingCoverageTest {

  @Test
  void lifecycleLoggingHandlesMissingInstanceAndSqlStateFailure() {
    MinioSlotDriver driver = mock(MinioSlotDriver.class, CALLS_REAL_METHODS);
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null);

    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "ACQUIRE", request, "res", "SUCCESS", 1L, null);
    var slot =
        new com.wxcount.kailash.sdk.dto.Slot(
            "slot-1",
            "minio",
            "res",
            null,
            null,
            null,
            com.wxcount.kailash.sdk.dto.SlotStatus.ALLOCATED,
            null,
            null,
            null,
            null,
            null);
    ReflectionTestUtils.invokeMethod(driver, "logLifecycle", "RELEASE", slot, "SUCCESS", 1L, null);
    var seed = new com.wxcount.kailash.sdk.dto.SeedRequest("slot-1", "res", null, null, null, null);
    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "PROVISION", seed, "SUCCESS", 1L, null);
    Object bytes = ReflectionTestUtils.invokeMethod(MinioSlotDriver.class, "readableBytes", 1024L);
    Object megabytes =
        ReflectionTestUtils.invokeMethod(MinioSlotDriver.class, "readableBytes", 1024L * 1024L);
    Object gigabytes =
        ReflectionTestUtils.invokeMethod(
            MinioSlotDriver.class, "readableBytes", 1024L * 1024L * 1024L);
    Object terabytes =
        ReflectionTestUtils.invokeMethod(
            MinioSlotDriver.class, "readableBytes", 1024L * 1024L * 1024L * 1024L);
    Object reason =
        ReflectionTestUtils.invokeMethod(
            MinioSlotDriver.class,
            "safeFailureReason",
            new java.sql.SQLException("secret", "42601"));

    assertThat(bytes).isEqualTo("1.0kb");
    assertThat(megabytes).isEqualTo("1.0mb");
    assertThat(gigabytes).isEqualTo("1.0gb");
    assertThat(terabytes).isEqualTo("1.0tb");
    assertThat(reason).isEqualTo("42601");
    Object unsupported =
        ReflectionTestUtils.invokeMethod(
            MinioSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(unsupported).isEqualTo("unsupported_operation");
    assertThat(driver.pickResourceSlot(java.util.List.of("existing-bucket"))).isEmpty();
    assertThat(driver.supportedVersions()).isEmpty();
    assertThat(driver.requiresInstances()).isTrue();
    assertThat(driver.requiresAdminCredentials()).isTrue();
    assertThatCode(() -> driver.prepareInstance(null)).doesNotThrowAnyException();
  }
}
