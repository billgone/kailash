/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SqlStatementInspectorTest {

  @Test
  void inspectReturnsOriginalSqlAndCountsOnlyStatementType() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    SqlStatementInspector inspector = new SqlStatementInspector(registryProvider(registry));
    String sql = "select secret_value from tenant_table where password = ?";

    assertThat(inspector.inspect(sql)).isSameAs(sql);
    inspector.inspect("INSERT INTO tenant_table VALUES (?)");
    inspector.inspect("UPDATE tenant_table SET value = ?");
    inspector.inspect("DELETE FROM tenant_table");
    inspector.inspect("CREATE TABLE tenant_table (value text)");

    assertThat(registry.get("kailash.sql.statements").tag("type", "select").counter().count())
        .isEqualTo(1.0);
    assertThat(registry.get("kailash.sql.statements").tag("type", "insert").counter().count())
        .isEqualTo(1.0);
    assertThat(registry.get("kailash.sql.statements").tag("type", "update").counter().count())
        .isEqualTo(1.0);
    assertThat(registry.get("kailash.sql.statements").tag("type", "delete").counter().count())
        .isEqualTo(1.0);
    assertThat(registry.get("kailash.sql.statements").tag("type", "ddl").counter().count())
        .isEqualTo(1.0);
    assertThat(registry.getMeters())
        .allSatisfy(meter -> assertThat(meter.getId().getTags()).hasSize(1));
  }

  @Test
  void inspectWithoutRegistryStillReturnsOriginalSql() {
    SqlStatementInspector inspector = new SqlStatementInspector(registryProvider(null));
    String sql = "select 1";

    assertThat(inspector.inspect(sql)).isSameAs(sql);
    assertThat(inspector.inspect(null)).isNull();
    assertThat(inspector.inspect(" ")).isEqualTo(" ");
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<MeterRegistry> registryProvider(MeterRegistry registry) {
    ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(registry);
    return provider;
  }
}
