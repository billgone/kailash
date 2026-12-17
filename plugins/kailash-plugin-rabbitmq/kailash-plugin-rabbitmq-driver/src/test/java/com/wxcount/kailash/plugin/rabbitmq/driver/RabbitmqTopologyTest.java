/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.wxcount.common.exception.BadRequestException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RabbitmqTopologyTest {

  @Test
  void queueDecl_rejectsNullArgumentValue() {
    assertThatThrownBy(
            () ->
                new RabbitmqTopology.QueueDecl(
                    "q",
                    true,
                    false,
                    false,
                    new HashMap<>(Map.of("x-max-length", 100)) {
                      {
                        put("x-max-length", null);
                      }
                    }))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("arguments must not contain null values: key=x-max-length");
  }
}
