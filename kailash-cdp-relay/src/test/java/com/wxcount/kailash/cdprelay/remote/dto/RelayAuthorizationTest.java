/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RelayAuthorizationTest {

  @Test
  @DisplayName(
      "toSlotView: six fields copied value-for-value, principal triple stays out of SlotView")
  void toSlotViewMapsSixFieldsAndDropsPrincipal() {
    Instant expiresAt = Instant.parse("2026-10-24T12:34:56Z");
    RelayAuthorization authorization =
        new RelayAuthorization(
            "slot-123",
            "chrome",
            "context-456",
            "chrome-1",
            "http://chrome-1:9222",
            expiresAt,
            "user-789",
            "agent-user",
            UserRole.AGENT);

    RelayAuthorizer.SlotView view = authorization.toSlotView();

    assertThat(view.slotId()).isEqualTo("slot-123");
    assertThat(view.category()).isEqualTo("chrome");
    assertThat(view.contextId()).isEqualTo("context-456");
    assertThat(view.instanceName()).isEqualTo("chrome-1");
    assertThat(view.chromeHttpBase()).isEqualTo("http://chrome-1:9222");
    assertThat(view.expiresAt()).isEqualTo(expiresAt);
    assertThat(view.getClass().getRecordComponents())
        .extracting(RecordComponent::getName)
        .containsExactly(
            "slotId", "category", "contextId", "instanceName", "chromeHttpBase", "expiresAt")
        .doesNotContain("userId", "username", "role");
  }
}
