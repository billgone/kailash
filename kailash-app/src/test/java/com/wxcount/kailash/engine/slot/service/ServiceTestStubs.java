/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import java.util.List;

public final class ServiceTestStubs {

  private ServiceTestStubs() {}

  public static PlacedInstance placedOn(String category, String name) {
    return new PlacedInstance(instanceRow(category, name), List.of(), false, false);
  }

  public static InstanceEntity instanceRow(String category, String name) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(category);
    entity.setName(name);
    entity.setHealthy(true);
    entity.setCapacity(10);
    entity.setEndpoint("http://" + name + ":19000");
    return entity;
  }
}
