/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import java.util.Optional;

interface AgentRepositoryCustom {

  Optional<AgentEntity> findByAgentIdForUpdate(String agentId);
}
