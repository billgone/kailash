/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.app.web;

import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.Collection;
import java.util.stream.Collectors;
import tools.jackson.databind.exc.PropertyBindingException;

public final class UnknownFieldMessages {

  private static final int MAX_LISTED_FIELDS = 10;

  private static final int MAX_PROPERTY_LENGTH = 200;

  private UnknownFieldMessages() {}

  static String sanitizeProperty(String property) {
    String clean = property.replaceAll("\\p{Cc}", "");
    return clean.length() > MAX_PROPERTY_LENGTH
        ? clean.substring(0, MAX_PROPERTY_LENGTH) + "..."
        : clean;
  }

  public static String sanitizeValue(Object value) {
    return sanitizeProperty(String.valueOf(value));
  }

  public static String categoryOf(PropertyBindingException pbe) {
    Class<?> referring = pbe.getReferringClass();
    if (referring == null) {
      return null;
    }
    JsonTypeName typeName = referring.getAnnotation(JsonTypeName.class);
    return typeName == null || typeName.value().isBlank() ? null : typeName.value();
  }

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
    String key = sanitizeProperty(property);
    return "unknown field \"" + key + "\"" + forCategory + " (valid fields: " + fields + ")";
  }
}
