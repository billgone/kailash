/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceDeclarationValidator;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.sdk.driver.DriverCapability;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PoolDeclarationValidationTest {

  private final PgPluginProperties properties = new PgPluginProperties();
  private final PostgresSlotDriver driver =
      new PostgresSlotDriver(
          mock(InstanceCatalog.class),
          mock(CredentialGroupMembership.class),
          properties,
          mock(SnapshotStore.class),
          new SimpleMeterRegistry());

  @Test
  void pgDeclaresOnlyEmptyPool() {
    assertThat(driver.capabilities()).containsExactly(DriverCapability.EMPTY_POOL);
  }

  @Test
  void rejectsMissingPoolWhenEnabled() {
    assertInvalid(Map.of("poolEnabled", "true"), "pool is missing");
  }

  @Test
  void rejectsZeroCount() {
    assertInvalid(validPool("[{\"schemaSuffix\":\"app\",\"count\":0}]"), "count must be positive");
  }

  @Test
  void rejectsDuplicateGroup() {
    assertInvalid(
        validPool(
            "[{\"schemaSuffix\":\"app\",\"count\":1},"
                + "{\"schemaSuffix\":\"app\",\"createSchemaPrivilege\":false,\"count\":1}]"),
        "duplicate pool.warmup group");
  }

  @Test
  void rejectsCountSumAbovePoolCapacity() {
    assertInvalid(
        validPool(
            "[{\"schemaSuffix\":\"app\",\"count\":3},"
                + "{\"schemaSuffix\":\"other\",\"count\":1}]"),
        "count sum");
  }

  @Test
  void rejectsIllegalSuffix() {
    assertInvalid(validPool("[{\"schemaSuffix\":\"bad-name\",\"count\":1}]"), "schemaSuffix");
  }

  @Test
  void rejectsSuffixLongerThan51() {
    assertInvalid(
        validPool("[{\"schemaSuffix\":\"" + "a".repeat(52) + "\",\"count\":1}]"), "schemaSuffix");
  }

  @Test
  void rejectsInstanceCapacityAboveDriverMaximum() {
    assertInvalid(
        Map.of("poolEnabled", "false", InstanceHandle.CAPACITY_ATTRIBUTE, "51"),
        "capacity must be <= driver.maxCapacity()");
  }

  @Test
  void acceptsInstanceCapacityAtDriverMaximum() {
    InstanceHandle instance =
        new InstanceHandle(
            "pg-1",
            "postgresql",
            "18",
            managementUrl(),
            null,
            null,
            Map.of("poolEnabled", "false", InstanceHandle.CAPACITY_ATTRIBUTE, "50"));
    driver.validateInstanceDeclaration(instance);
  }

  @Test
  void legacyHandleWithoutCapacityStillValidatesPoolDeclaration() {
    Map<String, String> invalidPool =
        Map.of(
            "poolEnabled",
            "true",
            InstanceHandle.POOL_ENDPOINT_ATTRIBUTE,
            "jdbc:postgresql://pgbouncer:6432/kailash",
            InstanceHandle.POOL_ATTRIBUTE,
            "{\"capacity\":3,\"warmup\":[]}");
    assertInvalid(invalidPool, "pool.warmup must not be empty");
    Map<String, String> legacy =
        new java.util.HashMap<>(validPool("[{\"schemaSuffix\":\"app\",\"count\":1}]"));
    legacy.remove(InstanceHandle.CAPACITY_ATTRIBUTE);
    driver.validateInstanceDeclaration(
        new InstanceHandle("pg-1", "postgresql", "18", managementUrl(), null, null, legacy));
  }

  @Test
  void disabledPoolDoesNotRequireEndpointWhenPoolIsDeclared() {
    Map<String, String> attrs =
        new java.util.HashMap<>(validPool("[{\"schemaSuffix\":\"app\",\"count\":1}]"));
    attrs.put("poolEnabled", "false");
    attrs.remove(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE);
    driver.validateInstanceDeclaration(
        new InstanceHandle("pg-1", "postgresql", "18", managementUrl(), null, null, attrs));
  }

  @Test
  void disabledPoolWithOnlyEndpointPasses() {
    driver.validateInstanceDeclaration(
        new InstanceHandle(
            "pg-1",
            "postgresql",
            "18",
            managementUrl(),
            null,
            null,
            Map.of(
                "poolEnabled",
                "false",
                InstanceHandle.POOL_ENDPOINT_ATTRIBUTE,
                "jdbc:postgresql://pgbouncer:6432/kailash")));
  }

  @Test
  void disabledPoolStillRejectsInvalidPoolStructure() {
    assertInvalid(
        Map.of(
            "poolEnabled",
            "false",
            InstanceHandle.POOL_ATTRIBUTE,
            "{\"capacity\":3,\"warmup\":[]}"),
        "pool.warmup must not be empty");
  }

  @Test
  void rejectsCapacityAboveDriverMaximum() {
    Map<String, String> attrs =
        new java.util.HashMap<>(validPool("[{\"schemaSuffix\":\"app\",\"count\":1}]"));
    attrs.put("pool", "{\"capacity\":51,\"warmup\":[{\"schemaSuffix\":\"app\",\"count\":1}]}");
    assertInvalid(attrs, "driver.maxCapacity");
  }

  @Test
  void otherCategoryWithoutPoolIsUnaffected() {
    SlotDriver pg = mock(SlotDriver.class);
    SlotDriver redis = mock(SlotDriver.class, CALLS_REAL_METHODS);
    when(pg.categoryId()).thenReturn("postgresql");
    when(redis.categoryId()).thenReturn("redis");
    AgentDriverRegistry registry = new AgentDriverRegistry(java.util.List.of(pg, redis));
    clearInvocations(pg);
    AgentInstanceProperties properties = new AgentInstanceProperties();
    properties.getPool().getEmpty().setEnabled(true);
    AgentInstanceProperties.Instance instance = new AgentInstanceProperties.Instance();
    instance.setName("redis-1");
    instance.setCategory("redis");
    instance.setEndpoint("redis://redis:6379");
    instance.setCapacity(10);
    instance.setAttributes(Map.of("poolEnabled", "true"));
    properties.setInstances(java.util.List.of(instance));
    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    assertThat(catalog.require("redis", "redis-1").attributes())
        .containsEntry(InstanceHandle.CAPACITY_ATTRIBUTE, "10");
    AgentInstanceDeclarationValidator.validateDeclarations(properties, registry, catalog);

    verifyNoInteractions(pg);
  }

  @Test
  void pgbouncerVersion1262PassesAndMissingFails() throws Exception {
    Connection connection = mock(Connection.class);
    PGConnection pg = mock(PGConnection.class);
    when(connection.unwrap(PGConnection.class)).thenReturn(pg);
    when(pg.getParameterStatus("pgbouncer.version")).thenReturn("1.26.2").thenReturn(null);
    assertThat(PostgresSlotDriver.readPgbouncerVersion(connection)).isEqualTo("1.26.2");
    assertThat(PostgresSlotDriver.readPgbouncerVersion(connection)).isNull();
    assertThat(PostgresSlotDriver.supportsPoolIdleTimeout("1.26.2")).isTrue();
    assertThat(PostgresSlotDriver.supportsPoolIdleTimeout("1.26.10")).isTrue();
    assertThat(PostgresSlotDriver.supportsPoolIdleTimeout("1.26.1")).isFalse();
    assertThat(PostgresSlotDriver.supportsPoolIdleTimeout("1.25.2")).isFalse();
    assertThat(PostgresSlotDriver.supportsPoolIdleTimeout(null)).isFalse();
  }

  @Test
  void prepareValidatesExtensionWhitelistBeforeAnyConnection() {
    properties.setExtensions(java.util.List.of("bad-extension"));
    java.util.concurrent.atomic.AtomicInteger connections =
        new java.util.concurrent.atomic.AtomicInteger();
    PostgresSlotDriver preparedDriver =
        new PostgresSlotDriver(
            mock(InstanceCatalog.class),
            mock(CredentialGroupMembership.class),
            properties,
            mock(SnapshotStore.class),
            handle -> {
              connections.incrementAndGet();
              return mock(org.springframework.jdbc.core.JdbcTemplate.class);
            },
            new SimpleMeterRegistry());
    InstanceHandle instance =
        new InstanceHandle(
            "pg-1", "postgresql", "18", managementUrl(), null, null, Map.of("poolEnabled", "true"));

    assertThatThrownBy(() -> preparedDriver.prepareInstance(instance))
        .isInstanceOf(BadRequestException.class);
    assertThat(connections.get()).isZero();
  }

  @Test
  void consumerAddressPrefersPoolEndpointAndLegacyFallsBack() {
    PgInstanceAddress management = PgInstanceAddress.parse("jdbc:postgresql://pg-1:5432/kailash");
    InstanceHandle pooled =
        new InstanceHandle(
            "pg-1",
            "postgresql",
            "18",
            managementUrl(),
            null,
            null,
            Map.of(
                InstanceHandle.POOL_ENDPOINT_ATTRIBUTE,
                "jdbc:postgresql://pgbouncer:6432/kailash"));
    assertThat(PostgresSlotDriver.consumerAddress(pooled, management))
        .isEqualTo(PgInstanceAddress.parse("jdbc:postgresql://pgbouncer:6432/kailash"));
    InstanceHandle legacy =
        new InstanceHandle("pg-1", "postgresql", "18", managementUrl(), null, null, Map.of());
    assertThat(PostgresSlotDriver.consumerAddress(legacy, management)).isSameAs(management);
  }

  private void assertInvalid(Map<String, String> attrs, String message) {
    InstanceHandle instance =
        new InstanceHandle("pg-1", "postgresql", "18", managementUrl(), null, null, attrs);
    assertThatThrownBy(() -> driver.validateInstanceDeclaration(instance))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining(message);
  }

  private static Map<String, String> validPool(String warmup) {
    return Map.of(
        "poolEnabled",
        "true",
        InstanceHandle.CAPACITY_ATTRIBUTE,
        "50",
        InstanceHandle.POOL_ENDPOINT_ATTRIBUTE,
        "jdbc:postgresql://pgbouncer:6432/kailash",
        "pool",
        "{\"capacity\":3,\"warmup\":" + warmup + "}");
  }

  private static String managementUrl() {
    return "jdbc:postgresql://pg-1:5432/kailash";
  }
}
