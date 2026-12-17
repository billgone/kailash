/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteReconcilePropertiesTest {

  @Test
  void defaults_passValidation() {
    RouteReconcileProperties props = new RouteReconcileProperties();

    assertThat(props.getInterval()).isEqualTo(Duration.ofSeconds(60));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void intervalBelowOneSecond_rejected() {
    RouteReconcileProperties props = new RouteReconcileProperties();
    props.setInterval(Duration.ofMillis(500));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("route-reconcile.interval");
  }

  @Test
  void intervalAtOneSecond_allowed() {
    RouteReconcileProperties props = new RouteReconcileProperties();
    props.setInterval(Duration.ofSeconds(1));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }
}
