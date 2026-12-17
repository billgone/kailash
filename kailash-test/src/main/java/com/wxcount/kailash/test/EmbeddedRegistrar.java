/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

public final class EmbeddedRegistrar {

  private final JdbcTemplate metaJdbc;
  private final DynamicAgentInstanceCatalog catalog;
  private final AgentDriverRegistry drivers;

  public EmbeddedRegistrar(
      JdbcTemplate metaJdbc, DynamicAgentInstanceCatalog catalog, AgentDriverRegistry drivers) {
    this.metaJdbc = metaJdbc;
    this.catalog = catalog;
    this.drivers = drivers;
  }

  public InstanceDescriptor register(String category, String name, InstanceRegistration reg) {
    catalog.declare(
        new InstanceHandle(
            name,
            category,
            reg.version(),
            reg.endpoint(),
            reg.managementUrl(),
            reg.adminCredentials(),
            null));
    return KailashInstanceFixtures.register(
        metaJdbc, category, name, reg, supportedVersionsOf(category));
  }

  private List<String> supportedVersionsOf(String category) {
    return drivers.tryGet(category).map(SlotDriver::supportedVersions).orElse(null);
  }

  public void deregister(String category, String name) {
    KailashInstanceFixtures.deregister(metaJdbc, category, name);
    Integer remaining =
        metaJdbc.queryForObject(
            "SELECT count(*) FROM ka_instance WHERE category = ? AND name = ?",
            Integer.class,
            category,
            name);
    if (remaining != null && remaining > 0) {
      org.slf4j.LoggerFactory.getLogger(EmbeddedRegistrar.class)
          .warn(
              "[kailash-test] embedded catalog entry kept for {}/{} — ka_instance row survived"
                  + " deregister (active slots still bound); the row remains a placement"
                  + " candidate",
              category,
              name);
      return;
    }
    catalog.forget(category, name);
  }
}
