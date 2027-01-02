/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.util.Locale;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Component
public class SqlStatementInspector implements StatementInspector {

  private static final long serialVersionUID = 1L;

  private transient MeterRegistry meterRegistry;

  SqlStatementInspector(ObjectProvider<MeterRegistry> meterRegistry) {
    this.meterRegistry = meterRegistry.getIfAvailable();
  }

  private void readObject(ObjectInputStream input) throws IOException, ClassNotFoundException {
    input.defaultReadObject();
    meterRegistry = Metrics.globalRegistry;
  }

  @Override
  public String inspect(String sql) {
    if (meterRegistry != null && sql != null && !sql.isBlank()) {
      Counter.builder("kailash.sql.statements")
          .tag("type", classify(sql))
          .description("SQL statements inspected by type; SQL text and parameters are not recorded")
          .register(meterRegistry)
          .increment();
    }
    return sql;
  }

  private static String classify(String sql) {
    String normalized = sql.stripLeading().toLowerCase(Locale.ROOT);
    if (normalized.startsWith("select")) {
      return "select";
    }
    if (normalized.startsWith("insert")) {
      return "insert";
    }
    if (normalized.startsWith("update")) {
      return "update";
    }
    if (normalized.startsWith("delete")) {
      return "delete";
    }
    if (normalized.startsWith("create")
        || normalized.startsWith("alter")
        || normalized.startsWith("drop")
        || normalized.startsWith("truncate")
        || normalized.startsWith("comment")) {
      return "ddl";
    }
    return "other";
  }

  @Configuration(proxyBeanMethods = false)
  static class SqlStatementInspectorConfiguration {

    @Bean
    HibernatePropertiesCustomizer sqlStatementInspectorCustomizer(
        SqlStatementInspector statementInspector) {
      return properties ->
          properties.put("hibernate.session_factory.statement_inspector", statementInspector);
    }
  }
}
