/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agentcore.embedded.EmbeddedAgentDispatcher;
import com.wxcount.kailash.agentcore.kernel.AgentKernel;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.InstanceService.InstanceOrigin;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotDriverResolver;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentSlotDriverResolverTest {

  private static final String CATEGORY = "mysql";
  private static final String INSTANCE_NAME = "pg-agent-1";
  private static final String AGENT_ID = "agent-a";

  private InstanceService instances;
  private AgentOperationService operations;
  private ObjectProvider<AgentKernel> embeddedKernel;
  private ObjectProvider<InstanceCatalog> embeddedCatalog;
  private AgentSlotDriverResolver resolver;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    instances = mock(InstanceService.class);
    operations = mock(AgentOperationService.class);
    embeddedKernel = mock(ObjectProvider.class);
    when(embeddedKernel.getIfAvailable()).thenReturn(null);
    embeddedCatalog = mock(ObjectProvider.class);
    when(embeddedCatalog.getIfAvailable()).thenReturn(mock(InstanceCatalog.class));
    resolver =
        new AgentSlotDriverResolver(
            instances,
            operations,
            JsonMapper.builder().build(),
            new EmbeddedAgentProperties(),
            embeddedKernel,
            embeddedCatalog);
  }

  private static SlotEntity boundSlot() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("slot-1");
    slot.setCategory(CATEGORY);
    slot.setInstanceName(INSTANCE_NAME);
    slot.setCreatedAt(Instant.now());
    return slot;
  }

  private static SlotEntity instancelessSlot() {
    SlotEntity slot = boundSlot();
    slot.setInstanceName(null);
    return slot;
  }

  private static ShellRequest shellRequest() {
    return new ShellRequest(
        "slot-1",
        "kg-abcd1234-0",
        null,
        new ShellSpec(null, null, null, null, null, null),
        new InstanceHandle(INSTANCE_NAME, CATEGORY, null, null, null, null, Map.of()));
  }

  @Test
  @DisplayName("agent row routes to RemoteAgentDispatcher dispatching under its agentId")
  void remoteAgentRoutesToRemoteDispatcher() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AGENT_ID)));

    SlotDriver driver = resolver.resolve(boundSlot());
    assertThat(driver).isInstanceOf(RemoteAgentDispatcher.class);

    driver.deprovision(shellRequest());
    verify(operations)
        .executeAndAwait(
            eq("DEPROVISION"), eq("slot-1"), eq(AGENT_ID), eq(INSTANCE_NAME), anyString());
  }

  @Test
  @DisplayName("same agentId resolves to the same cached RemoteAgentDispatcher")
  void sameAgentIdReturnsCachedDispatcher() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AGENT_ID)));

    assertThat(resolver.resolve(boundSlot()))
        .as("one dispatcher instance per agent (construct/reuse per the dispatcher javadoc)")
        .isSameAs(resolver.resolve(boundSlot()));
  }

  @Test
  @DisplayName("agent-embedded row with an assembled host routes to EmbeddedAgentDispatcher")
  void embeddedAgentIdMarkedForEmbedded() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)));
    when(embeddedKernel.getIfAvailable()).thenReturn(mock(AgentKernel.class));

    SlotDriver first = resolver.resolve(boundSlot());
    assertThat(first).isInstanceOf(EmbeddedAgentDispatcher.class);
    assertThat(resolver.resolve(boundSlot()))
        .as("the embedded shell is constructed once and cached (stateless passthrough)")
        .isSameAs(first);
  }

  @Test
  @DisplayName("configured embeddedId overrides the default convention for embedded routing")
  void configuredEmbeddedIdRoutesEmbedded() {
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    properties.setEmbeddedId("agent-in-process");
    AgentSlotDriverResolver configured =
        new AgentSlotDriverResolver(
            instances,
            operations,
            JsonMapper.builder().build(),
            properties,
            embeddedKernel,
            embeddedCatalog);
    when(embeddedKernel.getIfAvailable()).thenReturn(mock(AgentKernel.class));

    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin("agent-in-process")));
    assertThat(configured.resolve(boundSlot())).isInstanceOf(EmbeddedAgentDispatcher.class);

    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)));
    assertThat(configured.resolve(boundSlot())).isInstanceOf(RemoteAgentDispatcher.class);
  }

  @Test
  @DisplayName("agent-embedded row without an assembled host fails fast (ISE)")
  void embeddedAgentIdWithoutHostFailsFast() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)));

    assertThatThrownBy(() -> resolver.resolve(boundSlot()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("embedded")
        .hasMessageContaining("slot-1");
  }

  @Test
  @DisplayName("embedded routing with kernel but without a catalog fails fast (ISE)")
  void embeddedRoutingWithoutCatalogFailsFast() {
    when(embeddedKernel.getIfAvailable()).thenReturn(mock(AgentKernel.class));
    when(embeddedCatalog.getIfAvailable()).thenReturn(null);
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)));

    assertThatThrownBy(() -> resolver.resolve(boundSlot()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no same-JVM instance catalog")
        .hasMessageContaining("slot-1");
  }

  @Test
  @DisplayName("instanceless slot fails fast (ISE, engine is driver-free)")
  void instancelessSlotFailsFast() {
    assertThatThrownBy(() -> resolver.resolve(instancelessSlot()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no bound instance")
        .hasMessageContaining("slot-1");
  }

  @Test
  @DisplayName("bound instance row missing fails fast (ISE, placement of the old handleOf guard)")
  void slotWithoutInstanceRowFailsFast() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> resolver.resolve(boundSlot()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("bound instance row missing")
        .hasMessageContaining(INSTANCE_NAME);
  }

  @Test
  @DisplayName("resolve never checks WS connectivity up front (fail-fast at call time)")
  void resolveDoesNotRequireLiveConnection() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin("agent-never-connected")));

    assertThat(resolver.resolve(boundSlot())).isInstanceOf(RemoteAgentDispatcher.class);
    verify(operations, org.mockito.Mockito.never())
        .executeAndAwait(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("resolve(category, instance): embedded agent_id routes to embedded dispatcher")
  void resolveByInstance_embeddedRouting() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)));
    when(embeddedKernel.getIfAvailable()).thenReturn(org.mockito.Mockito.mock(AgentKernel.class));
    when(embeddedCatalog.getIfAvailable())
        .thenReturn(org.mockito.Mockito.mock(InstanceCatalog.class));

    assertThat(resolver.resolve(CATEGORY, INSTANCE_NAME))
        .isInstanceOf(EmbeddedAgentDispatcher.class);
  }

  @Test
  @DisplayName("resolve(category, instance): non-embedded agent_id routes to remote dispatcher")
  void resolveByInstance_remoteRouting() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin("agent-in-process")));

    assertThat(resolver.resolve(CATEGORY, INSTANCE_NAME)).isInstanceOf(RemoteAgentDispatcher.class);
  }

  @Test
  @DisplayName("resolve(category, instance): missing instance row fails fast (ISE)")
  void resolveByInstance_missingRowFailsFast() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> resolver.resolve(CATEGORY, INSTANCE_NAME))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(CATEGORY + "/" + INSTANCE_NAME);
  }

  @Test
  @DisplayName(
      "resolve(category, instance): resolve(SlotEntity) keeps slotId in the embedded ISE locator")
  void resolveBySlot_locatorCarriesSlotId() {
    when(instances.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)));

    assertThatThrownBy(() -> resolver.resolve(boundSlot()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("slot-1");
  }

  @Test
  @DisplayName(
      "SlotDriverResolver default resolve(category, instance) = InternalErrorException"
          + " (lambda impls are slot-anchored)")
  void resolverDefaultInstanceAddressedResolveThrowsInternalError() {
    SlotDriverResolver lambda = slot -> org.mockito.Mockito.mock(SlotDriver.class);

    assertThatThrownBy(() -> lambda.resolve(CATEGORY, INSTANCE_NAME))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("instance-addressed");
  }
}
