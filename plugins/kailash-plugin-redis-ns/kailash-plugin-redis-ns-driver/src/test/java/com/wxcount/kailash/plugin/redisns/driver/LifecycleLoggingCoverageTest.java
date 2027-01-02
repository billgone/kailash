/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns.driver;

import com.wxcount.kailash.sdk.dto.ShellRequest;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LifecycleLoggingCoverageTest {

  @Test
  void lifecycleLoggingHandlesMissingInstanceAndSqlStateFailure() {
    RedisNsSlotDriver driver = mock(RedisNsSlotDriver.class, CALLS_REAL_METHODS);
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null);

    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "ACQUIRE", request, "res", "SUCCESS", 1L, null);
    var seed = new com.wxcount.kailash.sdk.dto.SeedRequest("slot-1", "res", null, null, null, null);
    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "PROVISION", seed, "SUCCESS", 1L, null);
    Object reason =
        ReflectionTestUtils.invokeMethod(
            RedisNsSlotDriver.class,
            "safeFailureReason",
            new java.sql.SQLException("secret", "42601"));

    assertThat(reason).isEqualTo("42601");
  }

  @Test
  void restoreAndProbeFailureBranchesAreCovered() {
    RedisNsSlotDriver driver = mock(RedisNsSlotDriver.class, CALLS_REAL_METHODS);
    ShellRequest shell = mock(ShellRequest.class);
    when(shell.slotId()).thenReturn("slot-cross");
    when(shell.requestId())
        .thenReturn("req-cross")
        .thenThrow(new IllegalStateException("restore failed"))
        .thenReturn("req-cross");
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> driver.restoreCrossNamespace(shell, "missing"))
        .isInstanceOf(IllegalStateException.class);
    var seed =
        new com.wxcount.kailash.sdk.dto.SeedRequest("slot-seed", "res", null, null, null, null);
    driver.restoreCrossNamespace(seed, "missing");
    ShellRequest logs = mock(ShellRequest.class);
    when(logs.slotId())
        .thenReturn("slot-logs")
        .thenThrow(new IllegalStateException("logs failed"))
        .thenReturn("slot-logs");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> driver.probeLogs(logs, 1, 10, ""))
        .isInstanceOf(IllegalStateException.class);
    driver.prepareInstance(null);
    Object unsupported =
        ReflectionTestUtils.invokeMethod(
            RedisNsSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(unsupported).isEqualTo("unsupported_operation");
  }
}
