/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KailashMetaJsonTest {

  private Object previous;

  @AfterEach
  void restore() throws Exception {
    java.lang.reflect.Field field = KailashMetaJson.class.getDeclaredField("mapper");
    field.setAccessible(true);
    field.set(null, previous);
  }

  @Test
  void mapper_throwsIllegalStateWhenNotInstalled() throws Exception {
    java.lang.reflect.Field field = KailashMetaJson.class.getDeclaredField("mapper");
    field.setAccessible(true);
    previous = field.get(null);
    field.set(null, null);

    assertThatThrownBy(KailashMetaJson::mapper)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("KailashMetaJson not installed")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SystemErrorCode.ILLEGAL_STATE);
  }

  @Test
  void mapper_returnsInstalledMapper() {
    tools.jackson.databind.ObjectMapper installed =
        tools.jackson.databind.json.JsonMapper.builder().build();
    KailashMetaJson.install(installed);
    assertThat(KailashMetaJson.mapper()).isSameAs(installed);
  }
}
