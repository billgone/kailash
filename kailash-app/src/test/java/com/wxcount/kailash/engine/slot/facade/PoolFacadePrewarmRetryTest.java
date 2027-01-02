/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.pool.PoolMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.service.SlotDriverResolver;
import com.wxcount.kailash.engine.slot.service.SlotService;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PoolFacadePrewarmRetryTest {

  private static final String AGENT = "agent-retry";
  private static final String INSTANCE = "pg-retry";

  @Test
  void eligibleInstancesFailureIsRetriedOnNextRound() {
    PoolPrewarmService service = mock(PoolPrewarmService.class);
    PoolFacade facade = facade(service);
    when(service.eligibleInstances(AGENT))
        .thenThrow(new DataAccessResourceFailureException("meta db unavailable"))
        .thenReturn(List.of());

    facade.requestPrewarm(AGENT);
    facade.prewarmPendingAgents();
    facade.prewarmPendingAgents();

    verify(service, times(2)).eligibleInstances(AGENT);
  }

  @Test
  void claimMissingFailureIsRetriedOnNextRound() {
    PoolPrewarmService service = mock(PoolPrewarmService.class);
    PoolFacade facade = facade(service);
    InstanceEntity instance = new InstanceEntity();
    instance.setName(INSTANCE);
    when(service.eligibleInstances(AGENT)).thenReturn(List.of(instance));
    doThrow(new DataAccessResourceFailureException("meta db unavailable"))
        .doReturn(List.of())
        .when(facade)
        .claimMissingInTransaction(INSTANCE);

    facade.requestPrewarm(AGENT);
    facade.prewarmPendingAgents();
    facade.prewarmPendingAgents();

    verify(facade, times(2)).claimMissingInTransaction(INSTANCE);
  }

  @Test
  void warmupDeficitRequeuesAgentForNextRound() {
    PoolPrewarmService service = mock(PoolPrewarmService.class);
    PoolFacade facade = facade(service);
    InstanceEntity instance = new InstanceEntity();
    instance.setName(INSTANCE);
    instance.setPoolPrewarmCompleted(true);
    when(service.eligibleInstances(AGENT)).thenReturn(List.of(instance));
    when(service.hasWarmupDeficit(instance)).thenReturn(true, false);

    facade.requestPrewarm(AGENT);
    facade.prewarmPendingAgents();
    facade.prewarmPendingAgents();

    verify(service, times(2)).eligibleInstances(AGENT);
    verify(service, times(2)).hasWarmupDeficit(instance);
  }

  @Test
  void incompletePrewarmMarkerRequeuesEvenWithoutDeficit() {
    PoolPrewarmService service = mock(PoolPrewarmService.class);
    PoolFacade facade = facade(service);
    InstanceEntity instance = new InstanceEntity();
    instance.setName(INSTANCE);
    instance.setPoolPrewarmCompleted(false);
    when(service.eligibleInstances(AGENT)).thenReturn(List.of(instance));
    when(service.hasWarmupDeficit(instance)).thenReturn(false);

    facade.requestPrewarm(AGENT);
    facade.prewarmPendingAgents();
    facade.prewarmPendingAgents();

    verify(service, times(2)).eligibleInstances(AGENT);
  }

  @Test
  void purgeSkipsConfirmedTombstoneWhoseRetryIsDue() {
    PoolPrewarmService service = mock(PoolPrewarmService.class);
    PoolFacade facade = facade(service);
    var properties = new com.wxcount.kailash.engine.agent.AgentOperationProperties();
    properties.setOperationRetention(java.time.Duration.ofHours(1));
    org.springframework.test.util.ReflectionTestUtils.setField(
        facade, "agentOperationProperties", properties);
    var due = tombstone("due", java.time.Instant.now().minusSeconds(1));
    var future = tombstone("future", java.time.Instant.now().plusSeconds(3600));
    when(service.expiredDiscardTombstones(org.mockito.ArgumentMatchers.any()))
        .thenReturn(List.of(due, future));

    facade.purgeDiscardTombstones();

    verify(service, org.mockito.Mockito.never()).delete(due);
    verify(service).delete(future);
  }

  @Test
  void declarationConversionUsesRecycleWithOldIdentityAndNextIdentity() {
    PoolPrewarmService service = mock(PoolPrewarmService.class);
    var driver = mock(com.wxcount.kailash.sdk.driver.SlotDriver.class);
    var resolver = mock(SlotDriverResolver.class);
    when(resolver.resolve("postgresql", INSTANCE)).thenReturn(driver);
    InstanceService instances = mock(InstanceService.class);
    var instance = new InstanceEntity();
    instance.setName(INSTANCE);
    instance.setAgentId(AGENT);
    when(instances.findInstance("postgresql", INSTANCE))
        .thenReturn(java.util.Optional.of(instance));
    PoolFacade facade = facade(service, resolver, instances);
    SlotService slotService = mock(SlotService.class);
    when(slotService.shellSpecOf(org.mockito.ArgumentMatchers.any()))
        .thenReturn(
            new com.wxcount.kailash.sdk.dto.ShellSpec("shared_it", true, null, null, false, null));
    @SuppressWarnings("unchecked")
    org.springframework.beans.factory.ObjectProvider<SlotService> slotServices =
        mock(org.springframework.beans.factory.ObjectProvider.class);
    when(slotServices.getObject()).thenReturn(slotService);
    org.springframework.test.util.ReflectionTestUtils.setField(
        facade, "slotServices", slotServices);
    when(service.tenantId(INSTANCE)).thenReturn("tenant-1");
    var row = new com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity();
    row.setId("pool-convert");
    row.setInstanceName(INSTANCE);
    row.setSchemaSuffix("shared_it");
    row.setSchemaName("kg_old_app");
    row.setRoleName("kp_old_role");
    row.setNextSchemaName("kp_next_shared");
    row.setNextRoleName("kp_next_role");
    row.setNextPassword("next-secret");
    row.setState(com.wxcount.kailash.engine.pool.model.PgPoolResourceState.PREPARING);
    row.setCurrentAttempt(2);
    row.setGeneration(1);
    doReturn(List.of(row)).when(facade).claimMissingInTransaction(INSTANCE);
    doNothing().when(facade).recycleCompletion(anyString(), anyLong(), anyString(), anyBoolean());
    when(driver.deprovisionPool(org.mockito.ArgumentMatchers.any()))
        .thenReturn(
            new com.wxcount.kailash.sdk.driver.AcquireResult(
                new com.wxcount.kailash.sdk.dto.SlotCredentials(
                    "kp_next_role", "next-secret", null),
                "kp_next_shared",
                new com.wxcount.kailash.plugin.pg.PgConnection(
                    "postgresql", "pooler", 6432, "db", "kp_next_shared", null),
                "pool-convert",
                1L,
                2L));

    facade.prewarmInstance(INSTANCE);

    var request =
        org.mockito.ArgumentCaptor.forClass(com.wxcount.kailash.sdk.dto.ShellRequest.class);
    verify(driver).deprovisionPool(request.capture());
    assertThat(request.getValue().poolAction())
        .isEqualTo(com.wxcount.kailash.sdk.dto.PoolAction.RECYCLE);
    assertThat(request.getValue().resourceName()).isEqualTo("kg_old_app");
    assertThat(request.getValue().slotUsername()).isEqualTo("kp_old_role");
    assertThat(request.getValue().poolNextSchema()).isEqualTo("kp_next_shared");
    assertThat(request.getValue().poolNextRole()).isEqualTo("kp_next_role");
    verify(facade).recycleCompletion(eq("pool-convert"), eq(2L), anyString(), eq(true));
  }

  private static com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity tombstone(
      String id, java.time.Instant retryAt) {
    var row = new com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity();
    row.setId(id);
    row.setState(com.wxcount.kailash.engine.pool.model.PgPoolResourceState.DISCARDING);
    row.setCleanupConfirmedAt(java.time.Instant.now().minusSeconds(7200));
    row.setNextRetryAt(retryAt);
    return row;
  }

  private static PoolFacade facade(PoolPrewarmService service) {
    return facade(service, mock(SlotDriverResolver.class), mock(InstanceService.class));
  }

  private static PoolFacade facade(PoolPrewarmService service, SlotDriverResolver resolver) {
    return facade(service, resolver, mock(InstanceService.class));
  }

  private static PoolFacade facade(
      PoolPrewarmService service, SlotDriverResolver resolver, InstanceService instances) {
    AtomicReference<PoolFacade> self = new AtomicReference<>();
    PoolProperties properties = new PoolProperties();
    properties.getEmpty().setEnabled(true);
    PoolFacade facade =
        spy(
            new PoolFacade(
                service,
                instances,
                resolver,
                properties,
                JsonMapper.builder()
                    .registerSubtypes(
                        com.wxcount.kailash.plugin.pg.PgSlotSpec.class,
                        com.wxcount.kailash.plugin.pg.PgSeedSpec.class)
                    .build(),
                mock(AuditService.class),
                mock(PoolMetrics.class),
                () -> self.get()));
    self.set(facade);
    doReturn(List.of()).when(facade).claimMissingInTransaction(INSTANCE);
    return facade;
  }
}
