/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.controller;

import com.wxcount.kailash.engine.slot.facade.PoolFacade;
import com.wxcount.kailash.sdk.api.PoolAdminApi;
import com.wxcount.kailash.sdk.dto.PgPoolInstanceView;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/pg-pool")
public class PoolAdminController implements PoolAdminApi {

  private final PoolFacade facade;

  public PoolAdminController(PoolFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "listPgPoolResources")
  @GetMapping("/resources")
  public List<PgPoolInstanceView> listPgPoolResourcesEndpoint() {
    return listPgPoolResources();
  }

  @Operation(operationId = "discardPgPoolResource")
  @PostMapping("/resources/{id}/discard")
  public void discardPgPoolResourceEndpoint(@PathVariable("id") String id) {
    discardPgPoolResource(id);
  }

  @Override
  public List<PgPoolInstanceView> listPgPoolResources() {
    return facade.listPgPoolResources();
  }

  @Override
  public void discardPgPoolResource(String id) {
    facade.discardAsAdmin(id);
  }
}
