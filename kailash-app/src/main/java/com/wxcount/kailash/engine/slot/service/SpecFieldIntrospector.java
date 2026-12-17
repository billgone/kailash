/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.wxcount.kailash.sdk.dto.SpecFieldDoc;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SpecFieldIntrospector {

  private SpecFieldIntrospector() {}

  private static String jsonType(Class<?> type) {
    if (type == String.class || type == byte[].class) {
      return "string";
    }
    if (type == Integer.class || type == int.class || type == Long.class || type == long.class) {
      return "integer";
    }
    if (type == Boolean.class || type == boolean.class) {
      return "boolean";
    }
    if (List.class.isAssignableFrom(type)) {
      return "array";
    }

    return "object";
  }

  public static List<SpecFieldDoc> introspect(Class<?> specType) {

    List<Class<?>> hierarchy = new ArrayList<>();
    for (Class<?> c = specType; c != null && c != Object.class; c = c.getSuperclass()) {
      hierarchy.add(c);
    }
    Collections.reverse(hierarchy);
    List<SpecFieldDoc> result = new ArrayList<>();
    for (Class<?> c : hierarchy) {
      for (Field field : c.getDeclaredFields()) {
        if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
          continue;
        }
        result.add(
            new SpecFieldDoc(
                jsonName(field),
                jsonType(field.getType()),
                isRequired(field),
                descriptionOf(field)));
      }
    }
    return result;
  }

  private static String jsonName(Field field) {
    JsonProperty onField = field.getAnnotation(JsonProperty.class);
    if (onField != null && !onField.value().isEmpty()) {
      return onField.value();
    }
    Method accessor = findAccessor(field);
    if (accessor != null) {
      JsonProperty onAccessor = accessor.getAnnotation(JsonProperty.class);
      if (onAccessor != null && !onAccessor.value().isEmpty()) {
        return onAccessor.value();
      }
    }
    return field.getName();
  }

  private static boolean isRequired(Field field) {
    return field.isAnnotationPresent(NotNull.class)
        || field.isAnnotationPresent(NotBlank.class)
        || field.isAnnotationPresent(NotEmpty.class);
  }

  private static String descriptionOf(Field field) {
    Schema onField = field.getAnnotation(Schema.class);
    if (onField != null && !onField.description().isEmpty()) {
      return onField.description();
    }
    Method accessor = findAccessor(field);
    if (accessor != null) {
      Schema onAccessor = accessor.getAnnotation(Schema.class);
      if (onAccessor != null && !onAccessor.description().isEmpty()) {
        return onAccessor.description();
      }
    }
    return "";
  }

  private static Method findAccessor(Field field) {
    String name = field.getName();
    String capitalized = Character.toUpperCase(name.charAt(0)) + name.substring(1);
    for (String candidate : new String[] {name, "get" + capitalized, "is" + capitalized}) {
      try {
        Method m = field.getDeclaringClass().getMethod(candidate);
        if (m.getParameterCount() == 0) {
          return m;
        }
      } catch (NoSuchMethodException e) {

        continue;
      }
    }
    return null;
  }
}
