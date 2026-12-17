/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import java.util.Map;
import redis.clients.jedis.Jedis;

public final class AclPersistence {

  private AclPersistence() {}

  public static void saveIfPersisting(Jedis jedis, Map<String, String> instanceAttributes) {
    if ("true".equals(instanceAttributes.get(CamelliaInstanceAttributes.ACL_PERSIST))) {
      jedis.aclSave();
    }
  }
}
