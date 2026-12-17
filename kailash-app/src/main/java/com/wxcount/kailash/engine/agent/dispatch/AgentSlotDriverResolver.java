/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agentcore.embedded.EmbeddedAgentDispatcher;
import com.wxcount.kailash.agentcore.kernel.AgentKernel;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.InstanceService.InstanceOrigin;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotDriverResolver;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;

public class AgentSlotDriverResolver implements SlotDriverResolver {

  public static final String EMBEDDED_AGENT_ID = "agent-embedded";

  private final InstanceService instances;
  private final AgentOperationService operations;
  private final ObjectMapper mapper;
  private final EmbeddedAgentProperties embeddedProperties;
  private final ObjectProvider<AgentKernel> embeddedKernel;
  private final ObjectProvider<InstanceCatalog> embeddedCatalog;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile EmbeddedAgentDispatcher embeddedDispatcher;

  private final Map<String, RemoteAgentDispatcher> remoteDispatchers = new ConcurrentHashMap<>();

  public AgentSlotDriverResolver(
      InstanceService instances,
      AgentOperationService operations,
      ObjectMapper mapper,
      EmbeddedAgentProperties embeddedProperties,
      ObjectProvider<AgentKernel> embeddedKernel,
      ObjectProvider<InstanceCatalog> embeddedCatalog) {
    this.instances = instances;
    this.operations = operations;
    this.mapper = mapper;
    this.embeddedProperties = embeddedProperties;
    this.embeddedKernel = embeddedKernel;
    this.embeddedCatalog = embeddedCatalog;
  }

  @Override
  public SlotDriver resolve(SlotEntity slot) {
    if (slot.getInstanceName() == null) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot "
              + slot.getSlotId()
              + " (category "
              + slot.getCategory()
              + ") has no bound instance and the engine no longer carries drivers — agent-only"
              + " topology requires every slot to be placed on a registered instance (re-provision"
              + " the slot, or re-register the category's instances via an agent)");
    }
    return resolve(slot.getCategory(), slot.getInstanceName(), "slot " + slot.getSlotId());
  }

  @Override
  public SlotDriver resolve(String category, String instanceName) {
    return resolve(category, instanceName, instanceName);
  }

  private SlotDriver resolve(String category, String instanceName, String locator) {
    InstanceOrigin origin =
        instances
            .findOrigin(category, instanceName)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "bound instance row missing (manually deleted from DB?): "
                            + category
                            + "/"
                            + instanceName));
    if (embeddedProperties.getEmbeddedId().equals(origin.agentId())) {
      return embeddedDispatcher(locator);
    }
    return remoteDispatchers.computeIfAbsent(
        origin.agentId(), agentId -> new RemoteAgentDispatcher(agentId, operations, mapper));
  }

  private EmbeddedAgentDispatcher embeddedDispatcher(String slotId) {
    EmbeddedAgentDispatcher dispatcher = embeddedDispatcher;
    if (dispatcher != null) {
      return dispatcher;
    }
    AgentKernel kernel = embeddedKernel.getIfAvailable();
    if (kernel == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot "
              + slotId
              + " is bound to the embedded agent ("
              + embeddedProperties.getEmbeddedId()
              + ") but no embedded agent host is assembled in this process — enable the embedded"
              + " host (agent kernel components) or re-register the instance under a remote agent");
    }
    InstanceCatalog catalog = embeddedCatalog.getIfAvailable();
    if (catalog == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot "
              + slotId
              + " is bound to the embedded agent ("
              + embeddedProperties.getEmbeddedId()
              + ") but no same-JVM instance catalog is assembled — the embedded host must provide"
              + " one alongside the agent kernel (handle enrichment source)");
    }
    dispatcher = new EmbeddedAgentDispatcher(kernel, catalog);
    embeddedDispatcher = dispatcher;
    return dispatcher;
  }
}
