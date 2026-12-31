/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.sdk.slot.CredentialGroupState;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialGroupEntityTest {

  @Test
  void credentialGroupState_hasOnlyPendingActiveAndReleasing() {
    assertThat(CredentialGroupState.values())
        .extracting(Enum::name)
        .containsExactly("PENDING", "ACTIVE", "RELEASING");
  }

  @Test
  void credentialGroupEntity_stateDefaultsToPendingAndIsStoredAsString() throws Exception {
    CredentialGroupEntity entity = new CredentialGroupEntity("pg", "pg-1", null, "group", "pw");

    assertThat(entity.getState()).isEqualTo(CredentialGroupState.PENDING);
    assertThatThrownBy(() -> CredentialGroupEntity.class.getDeclaredField("slotCount"))
        .isInstanceOf(NoSuchFieldException.class);
    assertThat(
            CredentialGroupEntity.class
                .getDeclaredField("state")
                .getAnnotation(Enumerated.class)
                .value())
        .isEqualTo(EnumType.STRING);
    assertThat(
            CredentialGroupEntity.class
                .getDeclaredField("state")
                .getAnnotation(Column.class)
                .nullable())
        .isFalse();
  }

  @Test
  void slotEntity_membershipColumnsAreNullablePlainValues() throws Exception {
    var groupId = SlotEntity.class.getDeclaredField("credentialGroupId");
    var leftAt = SlotEntity.class.getDeclaredField("credentialGroupLeftAt");

    assertThat(groupId.getType()).isEqualTo(Long.class);
    assertThat(groupId.getAnnotation(Column.class).nullable()).isTrue();
    assertThat(groupId.isAnnotationPresent(ManyToOne.class)).isFalse();
    assertThat(leftAt.getType()).isEqualTo(Instant.class);
    assertThat(leftAt.getAnnotation(Column.class).nullable()).isTrue();
  }

  @Test
  void slotEntity_newMembershipFieldsDefaultToNull() {
    SlotEntity entity = new SlotEntity();

    assertThat(entity.getCredentialGroupId()).isNull();
    assertThat(entity.getCredentialGroupLeftAt()).isNull();
  }
}
