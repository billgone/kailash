/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.test.harness;

import com.wxcount.kailash.sdk.driver.SlotDriver;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class RecordingDriverConfiguration {

  @Bean
  static RecordingDriverPostProcessor recordingDriverPostProcessor() {
    return new RecordingDriverPostProcessor();
  }

  public static final class RecordingDriverPostProcessor implements BeanPostProcessor {

    private final Map<String, SequenceRecorder> recorders = new ConcurrentHashMap<>();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
      if (bean instanceof SlotDriver driver && !Proxy.isProxyClass(bean.getClass())) {
        SequenceRecorder recorder = SequenceRecorder.wrap(driver);
        recorders.put(driver.categoryId(), recorder);
        return recorder.proxy();
      }
      return bean;
    }

    public Optional<SequenceRecorder> recorderOf(String categoryId) {
      return Optional.ofNullable(recorders.get(categoryId));
    }
  }
}
