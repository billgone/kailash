/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AgentRepository extends JpaRepository<AgentEntity, String>, AgentRepositoryCustom {

  @Query("select a.poolEmptyEnabled from AgentEntity a where a.agentId = :agentId")
  Boolean findPoolEmptyEnabledById(@Param("agentId") String agentId);
}
