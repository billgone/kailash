/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Optional;

class AgentRepositoryCustomImpl implements AgentRepositoryCustom {

  @PersistenceContext private EntityManager entityManager;

  @Override
  public Optional<AgentEntity> findByAgentIdForUpdate(String agentId) {
    List<AgentEntity> rows =
        entityManager
            .createQuery(
                "select a from AgentEntity a where a.agentId = :agentId", AgentEntity.class)
            .setParameter("agentId", agentId)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .getResultList();
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    AgentEntity entity = rows.get(0);

    entityManager.refresh(entity);
    return Optional.of(entity);
  }
}
