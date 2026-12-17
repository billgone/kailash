/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.app.web;

import java.util.Collection;
import java.util.stream.Collectors;

public final class UnknownFieldMessages {

  private static final int MAX_LISTED_FIELDS = 10;

  private UnknownFieldMessages() {}

  public static String unknownField(
      String property, Collection<Object> knownPropertyIds, String category) {
    String fields = "";
    if (knownPropertyIds != null) {
      fields =
          knownPropertyIds.stream()
              .map(String::valueOf)
              .sorted()
              .limit(MAX_LISTED_FIELDS)
              .collect(Collectors.joining(", "));
      if (knownPropertyIds.size() > MAX_LISTED_FIELDS) {
        fields += ", ...";
      }
    }
    String forCategory =
        category == null || category.isBlank() ? "" : " for category \"" + category + "\"";
    return "unknown field \"" + property + "\"" + forCategory + " (valid fields: " + fields + ")";
  }
}
