/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MysqlDumpScriptSplitter {

  private static final String DELIMITER_KEYWORD = "delimiter";

  private MysqlDumpScriptSplitter() {}

  public static List<String> split(String script) {
    List<String> statements = new ArrayList<>();
    String delimiter = ";";
    StringBuilder current = new StringBuilder();
    boolean sawCode = false;
    boolean atLineStart = true;
    int i = 0;
    int n = script.length();
    while (i < n) {
      char c = script.charAt(i);

      if (atLineStart
          && script.regionMatches(true, i, DELIMITER_KEYWORD, 0, DELIMITER_KEYWORD.length())) {
        if (sawCode) {
          throw new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "DELIMITER directive appeared mid-statement (script is not mysqldump-shaped): "
                  + preview(current));
        }
        int lineEnd = script.indexOf('\n', i);
        if (lineEnd < 0) {
          lineEnd = n;
        }
        String token = script.substring(i + DELIMITER_KEYWORD.length(), lineEnd).trim();
        if (token.isEmpty()) {
          throw new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "DELIMITER directive without a token (line: " + preview(current) + ")");
        }
        delimiter = token;
        current.setLength(0);
        atLineStart = true;
        i = lineEnd < n ? lineEnd + 1 : n;
        continue;
      }

      if (c == '\'' || c == '"' || c == '`') {
        i = scanQuoted(script, i, current);
        sawCode = true;
        atLineStart = false;
        continue;
      }

      if (c == '-' && script.startsWith("--", i) && isLineCommentContinuation(script, i)) {
        i = scanLineComment(script, i);
        continue;
      }
      if (c == '#') {
        i = scanLineComment(script, i);
        continue;
      }

      if (c == '/' && script.startsWith("/*", i)) {
        if (i + 2 < n && script.charAt(i + 2) == '!') {
          sawCode = true;
        }
        i = scanBlockComment(script, i, current);
        continue;
      }

      if (script.startsWith(delimiter, i)) {
        if (sawCode) {
          statements.add(current.toString().trim());
        }
        current.setLength(0);
        sawCode = false;
        i += delimiter.length();
        continue;
      }

      current.append(c);
      if (Character.isWhitespace(c)) {
        if (c == '\n') {
          atLineStart = true;
        }
      } else {
        sawCode = true;
        atLineStart = false;
      }
      i++;
    }

    if (sawCode) {
      statements.add(current.toString().trim());
    }
    return statements;
  }

  public static boolean isTriggerDefinition(String statement) {
    String lower = statement.toLowerCase(Locale.ROOT);
    return lower.contains("trigger") && lower.contains("for each row");
  }

  private static int scanQuoted(String script, int open, StringBuilder into) {
    char quote = script.charAt(open);
    into.append(quote);
    int i = open + 1;
    int n = script.length();
    while (i < n) {
      char c = script.charAt(i);
      into.append(c);
      if (c == '\\' && quote != '`') {

        if (i + 1 < n) {
          into.append(script.charAt(i + 1));
        }
        i += 2;
        continue;
      }
      if (c == quote) {

        if (i + 1 < n && script.charAt(i + 1) == quote) {
          into.append(quote);
          i += 2;
          continue;
        }
        return i + 1;
      }
      i++;
    }
    return n;
  }

  private static boolean isLineCommentContinuation(String script, int dashPos) {
    int after = dashPos + 2;
    if (after >= script.length()) {
      return true;
    }
    char c = script.charAt(after);
    return c == ' ' || c == '\t' || c == '\n' || c == '\r';
  }

  private static int scanLineComment(String script, int start) {
    int end = script.indexOf('\n', start);
    return end < 0 ? script.length() : end;
  }

  private static int scanBlockComment(String script, int start, StringBuilder into) {
    int end = script.indexOf("*/", start + 2);
    if (end < 0) {
      into.append(script, start, script.length());
      return script.length();
    }
    into.append(script, start, end + 2);
    return end + 2;
  }

  private static String preview(StringBuilder buffer) {
    String text = buffer.toString().trim();
    return text.length() <= 64 ? text : text.substring(0, 64) + "...";
  }
}
