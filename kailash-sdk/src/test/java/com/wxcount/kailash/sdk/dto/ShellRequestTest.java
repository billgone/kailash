/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class ShellRequestTest {

  @Test
  void compatConstructor_defaultsTenantIdToNull() {
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null, null);

    assertThat(request.slotId()).isEqualTo("slot-1");
    assertThat(request.resourceName()).isEqualTo("res");
    assertThat(request.slotUsername()).isEqualTo("user");
    assertThat(request.tenantId()).isNull();
    assertThat(request.credentialGroupId()).isNull();
  }

  @Test
  void fiveArgumentConstructor_defaultsTenantIdAndCredentialGroupIdToNull() {
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null);

    assertThat(request.tenantId()).isNull();
    assertThat(request.credentialGroupId()).isNull();
  }

  @Test
  void canonicalConstructor_carriesTenantId() {
    ShellRequest request = new ShellRequest("slot-2", "res", "user", null, null, null, "tenant-a");

    assertThat(request.tenantId()).isEqualTo("tenant-a");
    assertThat(request.credentialGroupId()).isNull();
  }

  @Test
  void eightArgumentConstructor_carriesCredentialGroupId() {
    ShellRequest request =
        new ShellRequest("slot-3", "res", "user", null, null, null, "tenant-a", 42L);

    assertThat(request.tenantId()).isEqualTo("tenant-a");
    assertThat(request.credentialGroupId()).isEqualTo(42L);
  }

  @Test
  void eightArgumentConstructor_defaultsTenantIdToNull() {
    ShellRequest request = new ShellRequest("slot-4", "res", "user", null, null, null, null, 42L);

    assertThat(request.tenantId()).isNull();
    assertThat(request.credentialGroupId()).isEqualTo(42L);
  }

  @Test
  void canonicalConstructor_serializesEveryPoolField() {
    ShellRequest request = pooledRequest();
    JsonMapper mapper = JsonMapper.builder().build();

    JsonNode json = mapper.valueToTree(request);

    assertThat(json.get("poolAction").asString()).isEqualTo("RECYCLE");
    assertThat(json.get("poolResourceId").asString()).isEqualTo("pool-resource");
    assertThat(json.get("poolGeneration").asLong()).isEqualTo(7L);
    assertThat(json.get("poolAttempt").asLong()).isEqualTo(3L);
    assertThat(json.get("poolNextSchema").asString()).isEqualTo("kp_next");
    assertThat(json.get("poolNextRole").asString()).isEqualTo("kp_next_role");
    assertThat(json.get("poolNextPassword").asString()).isEqualTo("next-secret");
    assertThat(json.get("poolPrepareEndpoint").asString())
        .isEqualTo("jdbc:postgresql://old-admin/db");
    assertThat(json.get("poolPreparePoolEndpoint").asString())
        .isEqualTo("jdbc:postgresql://old-pool/db");
    assertThat(json.get("poolWorker").asBoolean()).isFalse();
  }

  @Test
  void canonicalConstructor_carriesPoolWorkerSourceFlag() {
    ShellRequest base = pooledRequest();
    ShellRequest request =
        new ShellRequest(
            base.slotId(),
            base.resourceName(),
            base.slotUsername(),
            base.spec(),
            base.instance(),
            base.consumerSpec(),
            base.tenantId(),
            base.credentialGroupId(),
            base.poolAction(),
            base.poolResourceId(),
            base.poolGeneration(),
            base.poolAttempt(),
            base.poolNextSchema(),
            base.poolNextRole(),
            base.poolNextPassword(),
            base.poolPrepareEndpoint(),
            base.poolPreparePoolEndpoint(),
            base.requestId(),
            base.operationId(),
            base.agentId(),
            true);

    assertThat(request.poolWorker()).isTrue();
    assertThat(base.poolWorker()).isFalse();
  }

  @Test
  void logContextConstructor_carriesIdsAndLegacyConstructorDefaultsThemToNull() {
    ShellRequest request =
        new ShellRequest(
            "slot-1",
            "res",
            "user",
            null,
            null,
            null,
            null,
            null,
            PoolAction.RECYCLE,
            "pool-1",
            1L,
            2L,
            "next",
            "role",
            "secret",
            null,
            null,
            "req-1",
            "op-1",
            "agent-1");
    ShellRequest legacy = new ShellRequest("slot-1", "res", "user", null, null, null, null, null);

    assertThat(request.requestId()).isEqualTo("req-1");
    assertThat(request.operationId()).isEqualTo("op-1");
    assertThat(request.agentId()).isEqualTo("agent-1");
    assertThat(legacy.requestId()).isNull();
    assertThat(legacy.operationId()).isNull();
    assertThat(legacy.agentId()).isNull();
    assertThat(request.toString())
        .contains("requestId=req-1", "operationId=op-1", "agentId=agent-1")
        .doesNotContain("secret");
  }

  @Test
  void toString_redactsPoolPasswordAndNestedCredentials() {
    ShellRequest request = pooledRequest();

    assertThat(request.toString())
        .contains("poolNextPassword=****")
        .doesNotContain("next-secret", "admin-secret", "attribute-secret");
  }

  @Test
  void toString_handlesNullComponentsAndRedactsAbsentPassword() {
    ShellRequest request = new ShellRequest("slot-null", "res", "user", null, null, null);

    assertThat(request.toString())
        .contains("spec=null", "instance=null", "consumerSpec=null", "poolNextPassword=null")
        .doesNotContain("secret");

    SlotSpec spec = org.mockito.Mockito.mock(SlotSpec.class);
    org.mockito.Mockito.when(spec.category()).thenReturn("testcat");
    ShellSpec shell = org.mockito.Mockito.mock(ShellSpec.class);
    ShellRequest populated = new ShellRequest("slot", "res", "user", shell, null, spec);
    assertThat(populated.toString()).contains("consumerSpec=testcat").doesNotContain("spec=null");
  }

  @Test
  void compatibilityConstructors_defaultEveryPoolFieldToNull() {
    ShellRequest request = new ShellRequest("slot-1", "res", "user", null, null, null);

    assertThat(request.poolAction()).isNull();
    assertThat(request.poolResourceId()).isNull();
    assertThat(request.poolGeneration()).isNull();
    assertThat(request.poolAttempt()).isNull();
    assertThat(request.poolNextSchema()).isNull();
    assertThat(request.poolNextRole()).isNull();
    assertThat(request.poolNextPassword()).isNull();
    assertThat(request.poolWorker()).isFalse();
  }

  private static ShellRequest pooledRequest() {
    InstanceHandle instance =
        new InstanceHandle(
            "pg-1",
            "postgresql",
            null,
            "jdbc:postgresql://localhost/test",
            null,
            new SlotCredentials("admin", "admin-secret", null),
            Map.of("password", "attribute-secret"));
    return new ShellRequest(
        "pool-resource",
        "kp_old",
        "kp_role",
        null,
        instance,
        null,
        null,
        null,
        PoolAction.RECYCLE,
        "pool-resource",
        7L,
        3L,
        "kp_next",
        "kp_next_role",
        "next-secret",
        "jdbc:postgresql://old-admin/db",
        "jdbc:postgresql://old-pool/db");
  }
}
