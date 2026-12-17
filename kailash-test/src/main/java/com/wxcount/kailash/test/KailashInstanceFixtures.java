/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

public final class KailashInstanceFixtures {

  private static final Logger LOG = LoggerFactory.getLogger(KailashInstanceFixtures.class);

  public static final String EMBEDDED_AGENT_ID = "agent-embedded";

  private static final String DEFAULT_TENANT_ID = "tenant-default";

  private static final ObjectMapper VERSIONS_MAPPER = new ObjectMapper();

  private KailashInstanceFixtures() {}

  public static InstanceDescriptor register(
      JdbcTemplate metaJdbc,
      String category,
      String name,
      InstanceRegistration reg,
      List<String> supportedVersions) {
    if (reg.capacity() == null || reg.capacity() < 1) {
      throw new AssertionError(
          "[kailash-test] register instance requires capacity >= 1: " + category + "/" + name);
    }
    metaJdbc.update("DELETE FROM ka_instance WHERE category = ? AND name = ?", category, name);
    int inserted =
        metaJdbc.update(
            "INSERT INTO ka_instance (category, name, agent_id, tenant_id, version, endpoint,"
                + " management_url, admin_username, admin_password, admin_token, attributes,"
                + " registered_at, capacity, healthy, probe_failures, supported_versions)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, NULL, NULL, NULL, NULL, ?, ?, 1, 0, ?)",
            category,
            name,
            EMBEDDED_AGENT_ID,
            DEFAULT_TENANT_ID,
            reg.version(),
            reg.endpoint(),
            reg.managementUrl(),
            java.sql.Timestamp.from(java.time.Instant.now()),
            reg.capacity(),
            toJsonArray(supportedVersions));
    if (inserted != 1) {
      throw new AssertionError("[kailash-test] register instance failed: " + category + "/" + name);
    }
    return describe(metaJdbc, category, name);
  }

  private static String toJsonArray(List<String> supportedVersions) {
    if (supportedVersions == null) {
      return null;
    }
    try {
      return VERSIONS_MAPPER.writeValueAsString(supportedVersions);
    } catch (JacksonException e) {
      throw new AssertionError("[kailash-test] supported_versions serialization failed", e);
    }
  }

  public static void deregister(JdbcTemplate metaJdbc, String category, String name) {
    int removed =
        metaJdbc.update(
            "DELETE FROM ka_instance WHERE category = ? AND name = ? AND NOT EXISTS"
                + " (SELECT 1 FROM ka_slot s WHERE s.category = ka_instance.category"
                + " AND s.instance_name = ka_instance.name)",
            category,
            name);
    if (removed == 0) {
      LOG.warn(
          "[kailash-test] deregister tolerated 0 rows (teardown semantics: not registered or"
              + " active slots still bound): {}/{}",
          category,
          name);
    }
  }

  private static InstanceDescriptor describe(JdbcTemplate metaJdbc, String category, String name) {
    return metaJdbc.queryForObject(
        "SELECT name, category, version, endpoint, management_url, healthy, capacity,"
            + " agent_id, tenant_id, site FROM ka_instance WHERE category = ? AND name = ?",
        (rs, rowNum) ->
            new InstanceDescriptor(
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("version"),
                rs.getString("endpoint"),
                rs.getString("management_url"),
                rs.getBoolean("healthy"),
                0L,
                rs.getInt("capacity"),
                rs.getString("agent_id"),
                rs.getString("tenant_id"),
                rs.getString("site")),
        category,
        name);
  }

  public static InstanceRegistration registration(
      String version, String endpoint, SlotCredentials adminCredentials, int capacity) {
    return new InstanceRegistration(version, endpoint, null, adminCredentials, capacity, null);
  }
}
