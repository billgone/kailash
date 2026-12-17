/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import java.util.Map;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.exceptions.JedisDataException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AclPersistenceTest {

  @Test
  void aclPersistTrue_saves() {
    Jedis jedis = mock(Jedis.class);

    AclPersistence.saveIfPersisting(jedis, Map.of(CamelliaInstanceAttributes.ACL_PERSIST, "true"));

    verify(jedis).aclSave();
  }

  @Test
  void aclPersistAbsent_neverSaves() {
    Jedis jedis = mock(Jedis.class);

    AclPersistence.saveIfPersisting(jedis, Map.of(CamelliaInstanceAttributes.BACKEND_URL, "x"));

    verify(jedis, never()).aclSave();
  }

  @Test
  void aclPersistValueNotTrue_neverSaves() {
    Jedis jedis = mock(Jedis.class);

    AclPersistence.saveIfPersisting(jedis, Map.of(CamelliaInstanceAttributes.ACL_PERSIST, "TRUE"));

    verify(jedis, never()).aclSave();
  }

  @Test
  void saveRejected_propagatesFailFast() {
    Jedis jedis = mock(Jedis.class);
    when(jedis.aclSave()).thenThrow(new JedisDataException("ERR command not allowed"));

    assertThatThrownBy(
            () ->
                AclPersistence.saveIfPersisting(
                    jedis, Map.of(CamelliaInstanceAttributes.ACL_PERSIST, "true")))
        .isInstanceOf(JedisDataException.class);
  }
}
