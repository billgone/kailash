/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

@SpringBootApplication
@ComponentScan(
    basePackages = "com.wxcount",
    excludeFilters = {

      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(
          type = FilterType.CUSTOM,
          classes = AutoConfigurationExcludeFilter.class),
      @ComponentScan.Filter(
          type = FilterType.REGEX,
          pattern = "com\\.wxcount\\.kailash\\.cdprelay\\..*"),

      @ComponentScan.Filter(
          type = FilterType.REGEX,
          pattern = "com\\.wxcount\\.kailash\\.cdprelayapp\\..*"),

      @ComponentScan.Filter(
          type = FilterType.REGEX,
          pattern = "com\\.wxcount\\.kailash\\.agent\\..*")
    })

@SuppressWarnings("PMD.UseUtilityClass")
public class KailashApplication {

  public static void main(String[] args) {
    SpringApplication.run(KailashApplication.class, args);
  }
}
