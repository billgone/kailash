/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentRepository
    extends JpaRepository<AgentEntity, String>, AgentRepositoryCustom {}
