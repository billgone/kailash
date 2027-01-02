/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class AgentRegistryService {

  private final AgentRepository agentRepository;
  private final AuditEventRepository auditEventRepository;

  public AgentRegistryService(
      AgentRepository agentRepository, AuditEventRepository auditEventRepository) {
    this.agentRepository = agentRepository;
    this.auditEventRepository = auditEventRepository;
  }

  public void upsertAgent(
      String agentId, String pool, String tenantId, String site, double weight, Instant now) {
    upsertAgent(agentId, pool, tenantId, site, weight, now, null, null);
  }

  public void upsertAgent(
      String agentId,
      String pool,
      String tenantId,
      String site,
      double weight,
      Instant now,
      Boolean poolEmptyEnabled,
      Boolean poolInitializedEnabled) {
    AgentEntity agent = agentRepository.findById(agentId).orElseGet(AgentEntity::new);
    agent.setAgentId(agentId);
    agent.setLastHeartbeatAt(now);
    agent.setPool(pool);
    agent.setTenantId(tenantId);
    agent.setSite(site);
    agent.setWeight(weight);
    agent.setPoolEmptyEnabled(poolEmptyEnabled);
    agent.setPoolInitializedEnabled(poolInitializedEnabled);
    if (agent.getRegisteredAt() == null) {
      agent.setRegisteredAt(now);
    }
    agentRepository.save(agent);
    log.info(
        "[agent-registry] agent registered, agentId={}, pool={}, tenantId={}, site={}, weight={},"
            + " at={}",
        agentId,
        pool,
        tenantId,
        site,
        weight,
        now);
  }

  public Optional<AgentEntity> findAgent(String agentId) {
    return agentRepository.findById(agentId);
  }

  public Optional<AgentEntity> findAgentForUpdate(String agentId) {
    return agentRepository.findByAgentIdForUpdate(agentId);
  }

  public List<AgentEntity> listAgents() {
    return agentRepository.findAll();
  }

  public void touchHeartbeat(String agentId, Instant now) {
    AgentEntity agent =
        agentRepository
            .findById(agentId)
            .orElseThrow(
                () ->
                    new BadRequestException(
                        KailashErrorCode.INVALID_ARGUMENT,
                        "agent " + agentId + " is not registered, register before heartbeat"));
    agent.setLastHeartbeatAt(now);
    agentRepository.save(agent);
  }

  public boolean hasDownAlertSince(String agentId, Instant since) {
    return auditEventRepository.existsByEventTypeAndResourceNameAndOccurredAtAfter(
        AuditEventType.AGENT_DOWN_ALERT.name(), agentId, since);
  }
}
