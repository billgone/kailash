/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRegistryServiceTest {

  private AgentRepository repository;
  private AgentRegistryService service;

  @BeforeEach
  void setUp() {
    repository = mock(AgentRepository.class);
    when(repository.save(any(AgentEntity.class))).thenAnswer(call -> call.getArgument(0));
    service = new AgentRegistryService(repository, mock(AuditEventRepository.class));
  }

  @Test
  void upsertWritesBothSwitchesToEntity() {
    service.upsertAgent("agent-1", "PROVIDER", null, null, 1.0, Instant.now(), true, false);

    org.mockito.ArgumentCaptor<AgentEntity> captor =
        org.mockito.ArgumentCaptor.forClass(AgentEntity.class);
    org.mockito.Mockito.verify(repository).save(captor.capture());
    assertThat(captor.getValue().isPoolEmptyEnabled()).isTrue();
    assertThat(captor.getValue().isPoolInitializedEnabled()).isFalse();
  }

  @Test
  void reRegisterOverwritesAndThenClearsSwitches() {
    AgentEntity existing = new AgentEntity();
    existing.setAgentId("agent-1");
    existing.setPoolEmptyEnabled(false);
    existing.setPoolInitializedEnabled(true);
    when(repository.findById("agent-1")).thenReturn(Optional.of(existing));

    service.upsertAgent("agent-1", "PROVIDER", null, null, 1.0, Instant.now(), true, false);
    assertThat(existing.isPoolEmptyEnabled()).isTrue();
    assertThat(existing.isPoolInitializedEnabled()).isFalse();

    service.upsertAgent("agent-1", "PROVIDER", null, null, 1.0, Instant.now(), null, null);
    assertThat(existing.isPoolEmptyEnabled()).isNull();
    assertThat(existing.isPoolInitializedEnabled()).isNull();
  }
}
