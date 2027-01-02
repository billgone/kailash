/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned.driver;

import com.wxcount.kailash.sdk.dto.ShellRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LifecycleLoggingCoverageTest {

  @Test
  void lifecycleLoggingHandlesMissingInstanceAndSqlStateFailure() {
    RedisPinnedSlotDriver driver = mock(RedisPinnedSlotDriver.class, CALLS_REAL_METHODS);
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null);

    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "ACQUIRE", request, "res", "SUCCESS", 1L, null);
    var seed = new com.wxcount.kailash.sdk.dto.SeedRequest("slot-1", "res", null, null, null, null);
    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "PROVISION", seed, "SUCCESS", 1L, null);
    Object reason =
        ReflectionTestUtils.invokeMethod(
            RedisPinnedSlotDriver.class,
            "safeFailureReason",
            new java.sql.SQLException("secret", "42601"));

    assertThat(reason).isEqualTo("42601");
  }

  @Test
  void corruptSlotsAndMissingAdminCredentialsFailFast() {
    RedisPinnedSlotDriver driver = mock(RedisPinnedSlotDriver.class, CALLS_REAL_METHODS);
    Object flushed =
        ReflectionTestUtils.invokeMethod(
            driver,
            "flushOrphanRouteDbs",
            null,
            List.of(),
            List.of(),
            java.util.Arrays.asList((com.wxcount.kailash.sdk.dto.Slot) null));
    assertThat(flushed).isEqualTo(false);

    var instance =
        new com.wxcount.kailash.sdk.dto.InstanceHandle(
            "redis-1",
            "redis-pinned",
            null,
            "redis://host:6379",
            null,
            null,
            Map.of(
                com.wxcount.kailash.redis.common.CamelliaInstanceAttributes.BACKEND_URL,
                "redis://backend:6379"));
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                ReflectionTestUtils.invokeMethod(
                    RedisPinnedSlotDriver.class, "adminJedis", instance))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("adminCredentials");
    var credentials = mock(com.wxcount.kailash.sdk.dto.SlotCredentials.class);
    org.mockito.Mockito.when(credentials.username()).thenReturn("admin");
    var missingPassword =
        new com.wxcount.kailash.sdk.dto.InstanceHandle(
            "redis-1",
            "redis-pinned",
            null,
            "redis://host:6379",
            null,
            credentials,
            Map.of(
                com.wxcount.kailash.redis.common.CamelliaInstanceAttributes.BACKEND_URL,
                "redis://backend:6379"));
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                ReflectionTestUtils.invokeMethod(
                    RedisPinnedSlotDriver.class, "adminJedis", missingPassword))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("adminCredentials");
  }

  @Test
  void restoreAndProbeFailureBranchesAreCovered() {
    RedisPinnedSlotDriver driver = mock(RedisPinnedSlotDriver.class, CALLS_REAL_METHODS);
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
            RedisPinnedSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(unsupported).isEqualTo("unsupported_operation");
  }
}
