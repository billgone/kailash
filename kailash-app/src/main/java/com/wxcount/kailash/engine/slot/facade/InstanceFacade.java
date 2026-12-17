/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.sdk.api.InstancesApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InstanceFacade implements InstancesApi {

  private final InstanceService instanceService;

  public InstanceFacade(InstanceService instanceService) {
    this.instanceService = instanceService;
  }

  @Override
  @Transactional(readOnly = true)
  public List<InstanceDescriptor> listInstances(String category) {
    return instanceService.list(category, Authz.tenantOf(AuthContext.get()));
  }
}
