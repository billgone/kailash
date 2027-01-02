/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.service;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PoolPrewarmServiceTest {

  private PgPoolResourceRepository resources;
  private InstanceService instances;
  private PoolPrewarmService service;
  private InstanceEntity instance;

  @BeforeEach
  void setUp() {
    resources = mock(PgPoolResourceRepository.class);
    instances = mock(InstanceService.class);
    AgentRepository agents = mock(AgentRepository.class);
    when(agents.findPoolEmptyEnabledById("agent-1")).thenReturn(true);
    PoolProperties properties = new PoolProperties();
    properties.getEmpty().setEnabled(true);
    service =
        new PoolPrewarmService(
            resources, agents, instances, properties, JsonMapper.builder().build());
    instance = new InstanceEntity();
    instance.setName("pg-1");
    instance.setCategory("postgresql");
    instance.setAgentId("agent-1");
    instance.setCapabilities(List.of("EMPTY_POOL"));
    instance.setPoolCapacity(4);
    instance.setPoolEndpoint("jdbc:postgresql://pooler:6432/db");
    instance.setPoolWarmup(
        "[{\"schemaSuffix\":\"app\",\"createSchemaPrivilege\":false,\"count\":2}]");
  }

  @Test
  void missingResourceAttemptFailsFast() {
    when(resources.findById("missing")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.requireAttempt("missing"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("pool resource missing");
  }

  @Test
  void allocationUsesPersistedCompletionMarkerEvenAfterRowsDisappear() {
    instance.setPoolPrewarmCompleted(false);
    when(resources.findByInstanceNameOrderById("pg-1"))
        .thenReturn(
            List.of(
                resource("a", 1, PgPoolResourceState.READY),
                resource("b", 1, PgPoolResourceState.READY)));
    assertThat(service.isReadyForAllocation(instance)).isFalse();

    instance.setPoolPrewarmCompleted(true);
    when(resources.findByInstanceNameOrderById("pg-1")).thenReturn(List.of());
    assertThat(service.isReadyForAllocation(instance)).isTrue();
  }

  @Test
  void completionMarkerIsSetOnlyAfterEveryDeclaredGroupIsReady() {
    instance.setPoolPrewarmCompleted(false);
    when(resources.findByInstanceNameOrderById("pg-1"))
        .thenReturn(List.of(resource("a", 1, PgPoolResourceState.READY)));
    service.markPrewarmCompletedIfReady(instance);
    assertThat(instance.isPoolPrewarmCompleted()).isFalse();
    verify(instances, org.mockito.Mockito.never()).save(instance);

    when(resources.findByInstanceNameOrderById("pg-1"))
        .thenReturn(
            List.of(
                resource("a", 1, PgPoolResourceState.READY),
                resource("b", 1, PgPoolResourceState.READY)));
    service.markPrewarmCompletedIfReady(instance);
    assertThat(instance.isPoolPrewarmCompleted()).isTrue();
    verify(instances).save(instance);
  }

  @Test
  void fullPoolDeclarationChangeConvertsSurplusReadyRowsAndCanComplete() {
    instance.setPoolCapacity(50);
    instance.setPoolWarmup(
        "[{\"schemaSuffix\":\"shared_it\",\"createSchemaPrivilege\":false,\"count\":50}]");
    java.util.List<PgPoolResourceEntity> rows = new java.util.ArrayList<>();
    for (int i = 0; i < 50; i++) {
      rows.add(resource("row-" + i, 1, PgPoolResourceState.READY));
    }
    when(resources.findByInstanceNameOrderById("pg-1")).thenReturn(rows);
    when(resources.countByInstanceNameAndStateNot("pg-1", PgPoolResourceState.DISCARDING))
        .thenReturn(50L);
    when(resources.findByIdForUpdate(org.mockito.ArgumentMatchers.anyString()))
        .thenAnswer(
            inv ->
                java.util.Optional.ofNullable(
                    rows.stream()
                        .filter(row -> row.getId().equals(inv.getArgument(0)))
                        .findFirst()
                        .orElse(null)));
    when(resources.saveAndFlush(org.mockito.ArgumentMatchers.any(PgPoolResourceEntity.class)))
        .thenAnswer(inv -> inv.getArgument(0));

    var claimed = service.claimMissing(instance);

    assertThat(claimed).hasSize(50);
    assertThat(rows)
        .allSatisfy(
            row -> {
              assertThat(row.getSchemaSuffix()).isEqualTo("shared_it");
              assertThat(row.getState()).isEqualTo(PgPoolResourceState.PREPARING);
              assertThat(row.getNextSchemaName()).startsWith("kp_");
              assertThat(row.getNextRoleName()).startsWith("kp_");
            });
    rows.forEach(row -> row.setState(PgPoolResourceState.READY));
    service.markPrewarmCompletedIfReady(instance);
    assertThat(instance.isPoolPrewarmCompleted()).isTrue();
  }

  @Test
  void warmupDeficitTreatsInFlightGroupsAsCoveredButNotDiscardedRows() {
    when(resources.findByInstanceNameOrderById("pg-1"))
        .thenReturn(
            List.of(
                resource("a", 0, PgPoolResourceState.PREPARING),
                resource("b", 0, PgPoolResourceState.RECYCLING)));
    assertThat(service.hasWarmupDeficit(instance)).isFalse();

    when(resources.findByInstanceNameOrderById("pg-1"))
        .thenReturn(
            List.of(
                resource("a", 0, PgPoolResourceState.PREPARING),
                resource("b", 1, PgPoolResourceState.DISCARDING)));
    assertThat(service.hasWarmupDeficit(instance)).isTrue();
  }

  @Test
  void nextIdentityReadsOnlyNameProjection() {
    PgPoolResourceEntity row = resource("row-1", 1, PgPoolResourceState.RECYCLING);
    row.setSchemaName("kp_old_app");
    row.setRoleName("kp_old_role");
    PgPoolResourceRepository.ResourceNameProjection existing =
        mock(PgPoolResourceRepository.ResourceNameProjection.class);
    when(existing.getSchemaName()).thenReturn("kp_taken_app");
    when(existing.getRoleName()).thenReturn("kp_taken_role");
    when(resources.findNamesByInstanceName("pg-1")).thenReturn(List.of(existing));

    service.ensureNextIdentity(row);

    assertThat(row.getNextSchemaName()).startsWith("kp_").endsWith("_app");
    assertThat(row.getNextRoleName()).startsWith("kp_");
    assertThat(row.getNextSchemaName()).isNotEqualTo("kp_taken_app");
    assertThat(row.getNextRoleName()).isNotEqualTo("kp_taken_role");
    assertThat(row.getNextPassword()).isNotBlank();
    verify(resources).findNamesByInstanceName("pg-1");
    verify(resources, org.mockito.Mockito.never()).findByInstanceNameOrderById("pg-1");
    verify(resources).saveAndFlush(row);
  }

  private static PgPoolResourceEntity resource(
      String id, long generation, PgPoolResourceState state) {
    PgPoolResourceEntity row = new PgPoolResourceEntity();
    row.setId(id);
    row.setInstanceName("pg-1");
    row.setSchemaSuffix("app");
    row.setCreateSchemaPrivilege(false);
    row.setGeneration(generation);
    row.setState(state);
    return row;
  }
}
