/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.kailash.engine.slot.facade.InstanceFacade;
import com.wxcount.kailash.sdk.api.InstancesApi;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class InstanceController implements InstancesApi {

  private final InstanceFacade facade;

  public InstanceController(InstanceFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "listInstances")
  @GetMapping("/categories/{category}/instances")
  public List<InstanceDescriptor> listInstancesEndpoint(@PathVariable String category) {
    return listInstances(category);
  }

  @Override
  public List<InstanceDescriptor> listInstances(String category) {
    return facade.listInstances(category);
  }
}
