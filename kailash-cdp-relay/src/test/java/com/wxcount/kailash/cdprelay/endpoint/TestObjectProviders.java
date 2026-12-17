/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.ObjectProvider;

final class TestObjectProviders {

  private TestObjectProviders() {}

  static <T> ObjectProvider<T> fixed(T value) {
    return new ObjectProvider<>() {
      @Override
      public T getObject() {
        return value;
      }
    };
  }

  static <T> ObjectProvider<T> absent() {
    return new ObjectProvider<>() {
      @Override
      public T getObject() {
        throw new NoSuchBeanDefinitionException(Object.class);
      }
    };
  }
}
