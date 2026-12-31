/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;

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
}
