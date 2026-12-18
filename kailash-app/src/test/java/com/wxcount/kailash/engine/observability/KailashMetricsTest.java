/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.observability;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class KailashMetricsTest {

  @Test
  void recordBearerAuth_recordsCountAndDurationForEverySupportedOutcome() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    try {
      KailashMetrics metrics = new KailashMetrics(registry, mock(CategoryService.class));
      List<String> outcomes = List.of("hit", "miss", "rejected", "error");

      for (String outcome : outcomes) {
        Duration duration = Duration.ofNanos(1234L);
        metrics.recordBearerAuth(duration, outcome);

        Timer timer = registry.get("kailash.auth.bearer").tag("outcome", outcome).timer();
        assertThat(timer.count()).isEqualTo(1L);
        assertThat(timer.totalTime(TimeUnit.NANOSECONDS)).isEqualTo(1234.0);
      }
    } finally {
      registry.close();
    }
  }

  @Test
  void recordBearerAuth_rejectsNullOutcome() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    try {
      KailashMetrics metrics = new KailashMetrics(registry, mock(CategoryService.class));

      assertThatThrownBy(() -> metrics.recordBearerAuth(Duration.ofMillis(1), null))
          .isInstanceOf(InternalErrorException.class)
          .hasMessage("不支持的 Bearer 认证指标结果: null")
          .extracting(e -> ((InternalErrorException) e).getErrorCode())
          .isEqualTo(SystemErrorCode.ILLEGAL_STATE);
    } finally {
      registry.close();
    }
  }

  @Test
  void recordBearerAuth_rejectsUnsupportedOutcome() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    try {
      KailashMetrics metrics = new KailashMetrics(registry, mock(CategoryService.class));

      assertThatThrownBy(() -> metrics.recordBearerAuth(Duration.ofMillis(1), "unknown"))
          .isInstanceOf(InternalErrorException.class)
          .hasMessage("不支持的 Bearer 认证指标结果: unknown")
          .extracting(e -> ((InternalErrorException) e).getErrorCode())
          .isEqualTo(SystemErrorCode.ILLEGAL_STATE);
    } finally {
      registry.close();
    }
  }
}
