/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.contract.ProductVersion;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmbeddedAgentHostTest {

  private static final String CATEGORY = "postgresql";
  private static final String INSTANCE = "pg-1";

  private AgentRegistryFacade facade;
  private AgentDriverRegistry drivers;
  private LocalAgentInstanceCatalog catalog;
  private EmbeddedAgentHost host;
  private SlotDriver driver;

  @BeforeEach
  void setUp() {
    facade = mock(AgentRegistryFacade.class);
    drivers = mock(AgentDriverRegistry.class);
    catalog = mock(LocalAgentInstanceCatalog.class);
    driver = mock(SlotDriver.class);
    when(drivers.tryGet(CATEGORY)).thenReturn(Optional.of(driver));
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    host =
        new EmbeddedAgentHost(
            facade,
            properties,
            new EmbeddedAgentHostConfiguration.EmbeddedAgentConfig(agentProperties()),
            new ProductVersion(0, 11, 7),
            drivers,
            catalog,
            8);
  }

  private static AgentInstanceProperties agentProperties() {
    AgentInstanceProperties properties = new AgentInstanceProperties();
    properties.setHeartbeatInterval(Duration.ofSeconds(10));
    AgentInstanceProperties.Instance instance = new AgentInstanceProperties.Instance();
    instance.setName(INSTANCE);
    instance.setCategory(CATEGORY);
    instance.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    instance.setCapacity(10);
    properties.setInstances(List.of(instance));
    return properties;
  }

  @SuppressWarnings("unchecked")
  private AgentMessages.HeartbeatRequest capturedHeartbeat() {
    ArgumentCaptor<AgentMessages.HeartbeatRequest> captor =
        ArgumentCaptor.forClass(AgentMessages.HeartbeatRequest.class);
    verify(facade).heartbeatEmbedded(captor.capture());
    return captor.getValue();
  }

  @Test
  @DisplayName("startup declaration validation failure propagates before registerEmbedded")
  void onApplicationReady_declarationValidationFailureFailsFast() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());
    doThrow(new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "invalid endpoint shape"))
        .when(driver)
        .validateInstanceDeclaration(any());

    assertThatThrownBy(() -> host.onApplicationReady(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid endpoint shape");

    verify(facade, never())
        .registerEmbedded(
            any());

    verify(facade, never()).heartbeatEmbedded(any());
  }

  @Test
  @DisplayName("startup registration reports the engine product version as agentVersion")
  void onApplicationReady_registersWithEngineVersion() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());

    host.onApplicationReady(null);

    ArgumentCaptor<AgentMessages.RegisterRequest> captor =
        ArgumentCaptor.forClass(AgentMessages.RegisterRequest.class);
    verify(facade).registerEmbedded(captor.capture());
    assertThat(captor.getValue().agentVersion()).isEqualTo("0.11.7");
    host.destroy();
  }

  @Test
  @DisplayName("startup registration reports the configured PG management pool size")
  void onApplicationReady_reportsCustomPgPoolSize() {
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    host =
        new EmbeddedAgentHost(
            facade,
            properties,
            new EmbeddedAgentHostConfiguration.EmbeddedAgentConfig(agentProperties()),
            new ProductVersion(0, 11, 7),
            drivers,
            catalog,
            13,
            6);
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());

    host.onApplicationReady(null);

    ArgumentCaptor<AgentMessages.RegisterRequest> captor =
        ArgumentCaptor.forClass(AgentMessages.RegisterRequest.class);
    verify(facade).registerEmbedded(captor.capture());
    assertThat(captor.getValue().instances().get(0).pgPoolSize()).isEqualTo(13);
    assertThat(captor.getValue().instances().get(0).pgWorkerPoolSize()).isEqualTo(6);
    host.destroy();
  }

  @Test
  @DisplayName("startup preparation runs once per declared instance before registerEmbedded")
  void onApplicationReady_preparesInstanceBeforeRegister() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());

    host.onApplicationReady(null);

    var inOrder = org.mockito.Mockito.inOrder(driver, facade);
    inOrder.verify(driver).prepareInstance(any());
    inOrder.verify(facade).registerEmbedded(any());
  }

  @Test
  @DisplayName("startup preparation failure propagates before registerEmbedded")
  void onApplicationReady_preparationFailureFailsFast() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());
    doThrow(new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "missing extension hstore"))
        .when(driver)
        .prepareInstance(any());

    assertThatThrownBy(() -> host.onApplicationReady(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing extension hstore");

    verify(facade, never())
        .registerEmbedded(
            any());

    verify(facade, never()).heartbeatEmbedded(any());
  }

  @Test
  void onApplicationReady_reportsPoolDeclarationAndWarmupGroups() {
    AgentInstanceProperties properties = agentProperties();
    var pool = new AgentInstanceProperties.Instance.PoolDeclaration();
    pool.setCapacity(3);
    var group = new AgentInstanceProperties.Instance.WarmupGroup();
    group.setSchemaSuffix("app");
    group.setCreateSchemaPrivilege(true);
    group.setCount(3);
    pool.setWarmup(List.of(group));
    properties.getInstances().get(0).setPool(pool);
    properties.getInstances().get(0).setPoolEndpoint("jdbc:postgresql://pooler:6432/db");
    host =
        new EmbeddedAgentHost(
            facade,
            new EmbeddedAgentProperties(),
            new EmbeddedAgentHostConfiguration.EmbeddedAgentConfig(properties),
            new ProductVersion(0, 11, 7),
            drivers,
            catalog,
            8);
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());

    host.onApplicationReady(null);

    ArgumentCaptor<AgentMessages.RegisterRequest> captor =
        ArgumentCaptor.forClass(AgentMessages.RegisterRequest.class);
    verify(facade).registerEmbedded(captor.capture());
    var declared = captor.getValue().instances().get(0);
    assertThat(declared.pool().capacity()).isEqualTo(3);
    assertThat(declared.pool().warmup()).hasSize(1);
    assertThat(declared.pool().warmup().get(0).schemaSuffix()).isEqualTo("app");
    assertThat(declared.pool().warmup().get(0).createSchemaPrivilege()).isTrue();
    assertThat(declared.pool().warmup().get(0).count()).isEqualTo(3);
    assertThat(declared.poolEndpoint()).isEqualTo("jdbc:postgresql://pooler:6432/db");
    host.destroy();
  }

  @Test
  void heartbeatOnce_swallowsReportingFailure() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());
    doThrow(new IllegalStateException("meta unavailable")).when(facade).heartbeatEmbedded(any());

    org.assertj.core.api.Assertions.assertThatCode(host::heartbeatOnce).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("healthy probe reports healthy=true via the same-JVM heartbeatEmbedded channel")
  void heartbeatOnce_reportsHealthyViaDirectCall() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());

    when(driver.probeInstanceHealth(any()))
        .thenReturn(new InstanceHealth(true, "SELECT 1 ok", null, Map.of("connections", 5L)));

    host.heartbeatOnce();

    AgentMessages.HeartbeatRequest request = capturedHeartbeat();
    assertThat(request.instances()).hasSize(1);
    assertThat(request.instances().get(0).name()).isEqualTo(INSTANCE);
    assertThat(request.instances().get(0).category()).isEqualTo(CATEGORY);
    assertThat(request.instances().get(0).healthy()).isTrue();
    assertThat(request.instances().get(0).gauges()).containsEntry("connections", 5L);
    assertThat(request.instances().get(0).detail()).isEqualTo("SELECT 1 ok");
  }

  @Test
  @DisplayName(
      "unhealthy probe reports healthy=false (engine flips ka_instance.healthy on this feed)")
  void heartbeatOnce_reportsUnhealthy() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());

    when(driver.probeInstanceHealth(any())).thenReturn(InstanceHealth.down("boom reason"));

    host.heartbeatOnce();

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        capturedHeartbeat().instances().get(0);
    assertThat(report.healthy()).isFalse();
    assertThat(report.detail()).isEqualTo("boom reason");
  }

  @Test
  @DisplayName("probe recovery reports healthy=true again (flip-back rides the same feed)")
  void heartbeatOnce_recoveryFlipsBack() {
    ArgumentCaptor<AgentMessages.HeartbeatRequest> captor =
        ArgumentCaptor.forClass(AgentMessages.HeartbeatRequest.class);
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());
    when(driver.probeInstanceHealth(any()))
        .thenReturn(new InstanceHealth(false, null, null, null))
        .thenReturn(new InstanceHealth(true, null, null, null));

    host.heartbeatOnce();
    host.heartbeatOnce();

    verify(facade, org.mockito.Mockito.times(2)).heartbeatEmbedded(captor.capture());
    assertThat(captor.getAllValues().get(1).instances().get(0).healthy()).isTrue();
  }

  @Test
  @DisplayName("missing local driver reports healthy=false (same verdict as the standalone agent)")
  void heartbeatOnce_missingDriverReportsUnhealthy() {
    when(drivers.tryGet(CATEGORY)).thenReturn(Optional.empty());

    host.heartbeatOnce();

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        capturedHeartbeat().instances().get(0);
    assertThat(report.healthy()).isFalse();
    assertThat(report.detail()).isNull();
    verify(driver, never()).probeInstanceHealth(any());
  }

  @Test
  @DisplayName("probe throwing degrades to healthy=false without breaking the loop")
  void heartbeatOnce_probeThrowsReportsUnhealthy() {
    when(catalog.require(CATEGORY, INSTANCE)).thenReturn(handle());
    when(driver.probeInstanceHealth(any())).thenThrow(new RuntimeException("probe boom"));

    host.heartbeatOnce();

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        capturedHeartbeat().instances().get(0);
    assertThat(report.healthy()).isFalse();

    assertThat(report.detail()).isNull();
  }

  private static InstanceHandle handle() {
    return new InstanceHandle(
        INSTANCE,
        CATEGORY,
        "jdbc:postgresql://localhost:15432/kailash",
        null,
        null,
        null,
        Map.of());
  }
}
