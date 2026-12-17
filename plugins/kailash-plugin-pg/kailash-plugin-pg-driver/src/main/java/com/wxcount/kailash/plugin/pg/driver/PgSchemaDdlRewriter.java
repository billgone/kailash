/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import java.util.regex.Pattern;

public final class PgSchemaDdlRewriter {

  private static final Pattern RESTRICT_LINE =
      Pattern.compile("(?m)^[ \\t]*\\\\(?:un)?restrict[ \\t]+\\S+[ \\t]*$\\n?");

  private static final Pattern CREATE_SCHEMA_LINE =
      Pattern.compile("(?m)^CREATE SCHEMA[ \\t]+.*;[ \\t]*$\\n?");

  private static final String SET_SEARCH_PATH_LINE =
      "SELECT pg_catalog.set_config('search_path', '', false);";

  private PgSchemaDdlRewriter() {}

  public static String rewrite(String schemaDdl, String sourceSchema, String targetSchema) {
    String rewritten = RESTRICT_LINE.matcher(schemaDdl).replaceAll("");
    rewritten = CREATE_SCHEMA_LINE.matcher(rewritten).replaceAll("");
    rewritten = removeLine(rewritten, SET_SEARCH_PATH_LINE);

    rewritten =
        rewritten
            .replace("\"" + sourceSchema + "\".", "\"" + targetSchema + "\".")
            .replace(sourceSchema + ".", targetSchema + ".");
    return rewritten;
  }

  private static String removeLine(String text, String line) {
    return text.replace(line + "\n", "").replace(line, "");
  }
}
