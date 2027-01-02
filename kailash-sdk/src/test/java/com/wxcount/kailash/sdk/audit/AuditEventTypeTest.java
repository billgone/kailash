/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditEventTypeTest {

  @Test
  void values_countIs33() {
    assertEquals(33, AuditEventType.values().length);
  }

  @Test
  void valueOf_roundTrip() {
    for (AuditEventType t : AuditEventType.values()) {
      assertEquals(t, AuditEventType.valueOf(t.name()));
    }
  }

  @Test
  void allEventTypes_present() {
    assertEquals(AuditEventType.ACQUIRE, AuditEventType.valueOf("ACQUIRE"));
    assertEquals(AuditEventType.PROVISION, AuditEventType.valueOf("PROVISION"));
    assertEquals(AuditEventType.RELEASE, AuditEventType.valueOf("RELEASE"));
    assertEquals(AuditEventType.SNAPSHOT_CREATE, AuditEventType.valueOf("SNAPSHOT_CREATE"));
    assertEquals(AuditEventType.SNAPSHOT_RESTORE, AuditEventType.valueOf("SNAPSHOT_RESTORE"));

    assertEquals(AuditEventType.SNAPSHOT_DELETE, AuditEventType.valueOf("SNAPSHOT_DELETE"));
    assertEquals(AuditEventType.CATEGORY_ENABLE, AuditEventType.valueOf("CATEGORY_ENABLE"));
    assertEquals(AuditEventType.CATEGORY_DISABLE, AuditEventType.valueOf("CATEGORY_DISABLE"));
    assertEquals(AuditEventType.AUDIT_PURGE, AuditEventType.valueOf("AUDIT_PURGE"));
    assertEquals(AuditEventType.AUDIT_EXPORT, AuditEventType.valueOf("AUDIT_EXPORT"));
    assertEquals(AuditEventType.LOGIN, AuditEventType.valueOf("LOGIN"));
    assertEquals(AuditEventType.LOGIN_FAILED, AuditEventType.valueOf("LOGIN_FAILED"));
    assertEquals(AuditEventType.LOGOUT, AuditEventType.valueOf("LOGOUT"));
    assertEquals(AuditEventType.USER_CREATE, AuditEventType.valueOf("USER_CREATE"));
    assertEquals(AuditEventType.USER_DELETE, AuditEventType.valueOf("USER_DELETE"));
    assertEquals(
        AuditEventType.USER_PASSWORD_CHANGE, AuditEventType.valueOf("USER_PASSWORD_CHANGE"));
    assertEquals(AuditEventType.INSTANCE_REGISTER, AuditEventType.valueOf("INSTANCE_REGISTER"));
    assertEquals(AuditEventType.POOL_PREWARM, AuditEventType.valueOf("POOL_PREWARM"));
    assertEquals(AuditEventType.POOL_RECYCLE, AuditEventType.valueOf("POOL_RECYCLE"));
    assertEquals(AuditEventType.POOL_DISCARD, AuditEventType.valueOf("POOL_DISCARD"));
    assertEquals(AuditEventType.POOL_DISABLE, AuditEventType.valueOf("POOL_DISABLE"));
    assertEquals(AuditEventType.POOL_UNRECOVERABLE, AuditEventType.valueOf("POOL_UNRECOVERABLE"));
    assertEquals(AuditEventType.INSTANCE_DEREGISTER, AuditEventType.valueOf("INSTANCE_DEREGISTER"));
    assertEquals(
        AuditEventType.INSTANCE_HEALTH_CHANGE, AuditEventType.valueOf("INSTANCE_HEALTH_CHANGE"));
    assertEquals(
        AuditEventType.AGENT_COMPENSATION_FAILED,
        AuditEventType.valueOf("AGENT_COMPENSATION_FAILED"));

    assertEquals(
        AuditEventType.AGENT_OPERATION_STUCK, AuditEventType.valueOf("AGENT_OPERATION_STUCK"));
    assertEquals(AuditEventType.AGENT_DOWN, AuditEventType.valueOf("AGENT_DOWN"));
    assertEquals(AuditEventType.AGENT_UP, AuditEventType.valueOf("AGENT_UP"));
    assertEquals(AuditEventType.AGENT_DOWN_ALERT, AuditEventType.valueOf("AGENT_DOWN_ALERT"));

    assertEquals(
        AuditEventType.TENANT_FALLBACK_PROVIDER,
        AuditEventType.valueOf("TENANT_FALLBACK_PROVIDER"));
    assertEquals(AuditEventType.TENANT_SITE_SWITCH, AuditEventType.valueOf("TENANT_SITE_SWITCH"));
    assertEquals(AuditEventType.AFFINITY_REBIND, AuditEventType.valueOf("AFFINITY_REBIND"));
    assertEquals(
        AuditEventType.TENANT_POLICY_CHANGE, AuditEventType.valueOf("TENANT_POLICY_CHANGE"));
  }
}
