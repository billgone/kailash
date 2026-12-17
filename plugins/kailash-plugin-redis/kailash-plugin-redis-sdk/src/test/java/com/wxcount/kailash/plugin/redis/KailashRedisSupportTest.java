/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class KailashRedisSupportTest {

  @Test
  void parseDatabase_null_returnsNull() {
    assertNull(KailashRedisSupport.parseDatabase(null));
  }

  @Test
  void parseDatabase_numericString_returnsDbIndex() {
    assertEquals(3, KailashRedisSupport.parseDatabase("3"));
    assertEquals(0, KailashRedisSupport.parseDatabase("0"));
    assertEquals(15, KailashRedisSupport.parseDatabase("15"));
  }

  @Test
  void parseDatabase_nonNumeric_throwsNumberFormat() {

    assertThrows(
        NumberFormatException.class, () -> KailashRedisSupport.parseDatabase("not-a-number"));
  }
}
