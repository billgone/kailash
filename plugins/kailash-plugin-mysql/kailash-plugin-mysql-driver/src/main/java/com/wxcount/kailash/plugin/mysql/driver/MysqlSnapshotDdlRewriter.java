/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MysqlSnapshotDdlRewriter {

  private MysqlSnapshotDdlRewriter() {}

  public static String rewrite(String schemaDdl, String fromDatabase, String toDatabase) {
    return schemaDdl.replaceAll(
        Pattern.quote("`" + fromDatabase + "`"), Matcher.quoteReplacement("`" + toDatabase + "`"));
  }

  private static final Pattern DEFINER_CLAUSE =
      Pattern.compile("DEFINER\\s*=\\s*`(?:[^`]|``)+`@`(?:[^`]|``)+`", Pattern.CASE_INSENSITIVE);

  public static String stripDefiner(String statement) {
    return DEFINER_CLAUSE.matcher(statement).replaceAll("");
  }
}
