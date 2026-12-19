/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import org.springframework.boot.restclient.RestTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;

@Configuration(proxyBeanMethods = false)
public class RequestBodyBufferingConfiguration {

  private static final ClientHttpRequestInterceptor PASS_THROUGH =
      (request, body, execution) -> execution.execute(request, body);

  @Bean
  RestTemplateCustomizer requestBodyBufferingCustomizer() {
    return restTemplate -> restTemplate.getInterceptors().add(PASS_THROUGH);
  }
}
