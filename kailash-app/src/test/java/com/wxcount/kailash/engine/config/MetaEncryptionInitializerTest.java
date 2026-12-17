/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.InternalErrorException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetaEncryptionInitializerTest {

  private static final String KEY =
      Base64.getEncoder()
          .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII));

  @Test
  void initializer_installsEncryptor_forJpaConverters() throws Exception {
    clearHolder();
    new ApplicationContextRunner()
        .withUserConfiguration(MetaEncryptionInitializer.class)
        .withPropertyValues("kailash.meta.encryption.key=" + KEY)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(
                      MetaTextEncryptor.encryptor()
                          .decrypt(MetaTextEncryptor.encryptor().encrypt("value")))
                  .isEqualTo("value");
            });
  }

  @Test
  void missingKey_preventsStartup_andConverterFailsWhenHolderMissing() throws Exception {
    clearHolder();
    new ApplicationContextRunner()
        .withUserConfiguration(MetaEncryptionInitializer.class)
        .withPropertyValues("kailash.meta.encryption.key=")
        .run(context -> assertThat(context).hasFailed());

    clearHolder();
    assertThatThrownBy(() -> new MetaTextEncryptionConverter().convertToDatabaseColumn("value"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("not installed");
  }

  private static void clearHolder() throws Exception {
    Field field = MetaTextEncryptor.class.getDeclaredField("holder");
    field.setAccessible(true);
    field.set(null, null);
  }
}
