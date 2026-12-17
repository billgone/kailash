/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.util.ArrayList;
import java.util.List;

public final class AclRuleComposer {

  public static final List<String> SHARED_BASE =
      List.of(

          "-swapdb",
          "-move",
          "-migrate",
          "-copy",

          "-monitor",
          "-sync",
          "-psync",
          "-acl",

          "-config",
          "-debug",
          "-module",
          "-shutdown",
          "-slaveof",
          "-replicaof",
          "-function",

          "-flushdb",
          "-flushall",

          "-client|kill",
          "-client|pause",
          "-client|unpause",
          "-client|no-evict",
          "-client|no-touch");

  public static final List<String> PINNED_INCREMENT =
      List.of(
          "-select",
          "-flushdb",
          "-randomkey",
          "-pubsub",
          "-info",
          "-script|flush",
          "-script|kill",
          "-script|debug",
          "-function",
          "-fcall",
          "-fcall_ro");

  public static final List<String> NS_INCREMENT =
      List.of(
          "-select",
          "-flushdb",
          "-randomkey",
          "-pubsub",
          "-info",
          "-script|flush",
          "-script|kill",
          "-script|debug",
          "-function",
          "-fcall",
          "-fcall_ro");

  private AclRuleComposer() {}

  public static List<String> compose(String category) {
    return switch (category) {
      case "redis" -> SHARED_BASE;
      case "redis-pinned" -> sharedPlus(PINNED_INCREMENT);
      case "redis-ns" -> sharedPlus(NS_INCREMENT);
      default ->
          throw new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "unknown redis category for acl rules: "
                  + category
                  + " (expected redis/redis-pinned/redis-ns)");
    };
  }

  public static String proxyDisabledCommands() {
    return "RANDOMKEY,FCALL,FCALL_RO,TFCALL,TFCALLASYNC,FUNCTION,TFUNCTION";
  }

  public static String slotPrefix(String slotId) {
    return "1|" + slotId + "|";
  }

  public static String[] slotAclRules(String slotPassword, String channelPrefix) {
    List<String> rules = new ArrayList<>(SHARED_BASE.size() + 7);
    rules.add("on");
    rules.add(">" + slotPassword);
    rules.add("~*");
    rules.add("+@all");
    rules.addAll(SHARED_BASE);
    rules.add("&events:" + channelPrefix + ":*");
    rules.add("&t:*:events:" + channelPrefix + ":*");
    return rules.toArray(String[]::new);
  }

  private static List<String> sharedPlus(List<String> increment) {
    List<String> all = new ArrayList<>(SHARED_BASE.size() + increment.size());
    all.addAll(SHARED_BASE);
    all.addAll(increment);
    return List.copyOf(all);
  }
}
