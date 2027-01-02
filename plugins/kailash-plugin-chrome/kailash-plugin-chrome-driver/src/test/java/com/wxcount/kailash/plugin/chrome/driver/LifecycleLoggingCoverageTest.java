/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.kailash.sdk.dto.ShellRequest;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

class LifecycleLoggingCoverageTest {

  @Test
  void lifecycleLoggingHandlesMissingInstanceAndSqlStateFailure() {
    ChromeSlotDriver driver = mock(ChromeSlotDriver.class, CALLS_REAL_METHODS);
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null);

    ReflectionTestUtils.invokeMethod(
        driver, "logLifecycle", "ACQUIRE", request, "res", "SUCCESS", 1L, null);
    Object reason =
        ReflectionTestUtils.invokeMethod(
            ChromeSlotDriver.class,
            "safeFailureReason",
            new java.sql.SQLException("secret", "42601"));

    assertThat(reason).isEqualTo("42601");
    assertThat(driver.pickResourceSlot(java.util.List.of("existing-context"))).isEmpty();
  }
}
