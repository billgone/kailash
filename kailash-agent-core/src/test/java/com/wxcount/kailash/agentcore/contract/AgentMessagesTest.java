/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentMessagesTest {

  @Test
  void registerRequest_carriesAgentVersionAndFullInstanceInventory() {
    AgentMessages.RegisterRequest.AgentInstanceSpec spec =
        new AgentMessages.RegisterRequest.AgentInstanceSpec(
            "pg-main",
            "postgresql",
            "16.4",
            "pg.internal:5432",
            null,
            50,
            "site-a",
            2.0,
            List.of("16.*", "17.*"));
    assertThat(spec.name()).isEqualTo("pg-main");
    assertThat(spec.category()).isEqualTo("postgresql");
    assertThat(spec.version()).isEqualTo("16.4");
    assertThat(spec.endpoint()).isEqualTo("pg.internal:5432");
    assertThat(spec.managementUrl()).isNull();
    assertThat(spec.capacity()).isEqualTo(50);
    assertThat(spec.site()).isEqualTo("site-a");
    assertThat(spec.weight()).isEqualTo(2.0);
    assertThat(spec.supportedVersions()).containsExactly("16.*", "17.*");

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest("0.11.7", List.of(spec));
    assertThat(request.agentVersion()).isEqualTo("0.11.7");
    assertThat(request.instances()).containsExactly(spec);
  }

  @Test
  void instanceSpec_carriesWorkerPoolSizeAndCompatibilityConstructorDefaultsItToNull() {
    var spec =
        new AgentMessages.RegisterRequest.AgentInstanceSpec(
            "pg-main",
            "postgresql",
            "18",
            "pg.internal:5432",
            null,
            50,
            null,
            null,
            null,
            null,
            null,
            null,
            8,
            4);
    var legacy =
        new AgentMessages.RegisterRequest.AgentInstanceSpec(
            "pg-main", "postgresql", "18", "pg.internal:5432", null, 50, null, null, null);

    assertThat(spec.pgPoolSize()).isEqualTo(8);
    assertThat(spec.pgWorkerPoolSize()).isEqualTo(4);
    assertThat(legacy.pgPoolSize()).isNull();
    assertThat(legacy.pgWorkerPoolSize()).isNull();
  }

  @Test
  void poolWireRecords_carrySwitchesDeclarationAndWarmupGroups() {
    var empty = new AgentMessages.RegisterRequest.LayerSwitch(true);
    var initialized = new AgentMessages.RegisterRequest.LayerSwitch(false);
    var switches = new AgentMessages.RegisterRequest.PoolSwitches(empty, initialized);
    assertThat(switches.empty()).isSameAs(empty);
    assertThat(switches.initialized()).isSameAs(initialized);
    assertThat(empty.enabled()).isTrue();
    assertThat(initialized.enabled()).isFalse();

    var group = new AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup("app", true, 3);
    var declaration =
        new AgentMessages.RegisterRequest.AgentInstanceSpec.PoolDeclaration(3, List.of(group));
    assertThat(declaration.capacity()).isEqualTo(3);
    assertThat(declaration.warmup()).containsExactly(group);
    assertThat(group.schemaSuffix()).isEqualTo("app");
    assertThat(group.createSchemaPrivilege()).isTrue();
    assertThat(group.count()).isEqualTo(3);
  }

  @Test
  void registerResponse_carriesEngineVersionAndHeartbeatInterval() {
    AgentMessages.RegisterResponse response = new AgentMessages.RegisterResponse("0.11.7", 10L);

    assertThat(response.engineVersion()).isEqualTo("0.11.7");
    assertThat(response.heartbeatIntervalSeconds()).isEqualTo(10L);
  }

  @Test
  void heartbeatRequest_carriesHealthAndWatermarkGauges() {
    AgentMessages.HeartbeatRequest.AgentInstanceHealth health =
        new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
            "pg-main",
            "postgresql",
            Boolean.TRUE,
            Set.of("ctx-1"),
            Map.of("connections", 12L, "connections_limit", 100L),
            "SELECT 1 ok");
    assertThat(health.name()).isEqualTo("pg-main");
    assertThat(health.category()).isEqualTo("postgresql");
    assertThat(health.healthy()).isTrue();
    assertThat(health.discoveredContexts()).containsExactly("ctx-1");
    assertThat(health.gauges())
        .containsEntry("connections", 12L)
        .containsEntry("connections_limit", 100L);
    assertThat(health.detail()).isEqualTo("SELECT 1 ok");

    AgentMessages.HeartbeatRequest request = new AgentMessages.HeartbeatRequest(List.of(health));
    assertThat(request.instances()).containsExactly(health);
  }

  @Test
  void heartbeatHealth_gaugesNullableWithoutWatermarkCollection() {

    AgentMessages.HeartbeatRequest.AgentInstanceHealth health =
        new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
            "es-main", "elasticsearch", Boolean.FALSE, null, null, null);
    assertThat(health.gauges()).isNull();
    assertThat(health.discoveredContexts()).isNull();
    assertThat(health.detail()).isNull();
    assertThat(health.healthy()).isFalse();
  }
}
