/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.wxcount.kailash.sdk.dto.ShellRequest;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

class LifecycleLoggingCoverageTest {

  @Test
  void lifecycleLoggingHandlesMissingInstanceAndSqlStateFailure() {
    RabbitmqSlotDriver driver = mock(RabbitmqSlotDriver.class, CALLS_REAL_METHODS);
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null);

    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "ACQUIRE", request, "res", "SUCCESS", 1L, null);
    var seed = new com.wxcount.kailash.sdk.dto.SeedRequest("slot-1", "res", null, null, null, null);
    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "PROVISION", seed, "SUCCESS", 1L, null);
    Object reason =
        ReflectionTestUtils.invokeMethod(
            RabbitmqSlotDriver.class,
            "safeFailureReason",
            new java.sql.SQLException("secret", "42601"));

    assertThat(reason).isEqualTo("42601");
  }
}
