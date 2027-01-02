/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgPoolResourceEntityTest {

  @Test
  void createSchemaPrivilege_normalizesNullFalseAndTrue() {
    PgPoolResourceEntity entity = new PgPoolResourceEntity();

    entity.setCreateSchemaPrivilege(null);
    assertThat(entity.isCreateSchemaPrivilege()).isFalse();

    entity.setCreateSchemaPrivilege(false);
    assertThat(entity.isCreateSchemaPrivilege()).isFalse();

    entity.setCreateSchemaPrivilege(true);
    assertThat(entity.isCreateSchemaPrivilege()).isTrue();
  }

  @Test
  void stateSetterAllowsInitialSameAndLegalTransitions() {
    PgPoolResourceEntity entity = new PgPoolResourceEntity();
    entity.setState(PgPoolResourceState.PREPARING);
    entity.setState(PgPoolResourceState.PREPARING);
    entity.setState(PgPoolResourceState.READY);
    entity.setState(PgPoolResourceState.IN_USE);
    entity.setState(PgPoolResourceState.DISCARDING);
    entity.setState(PgPoolResourceState.DISCARDING);
    assertThat(entity.getState()).isEqualTo(PgPoolResourceState.DISCARDING);
  }

  @Test
  void stateSetterRejectsIllegalTransition() {
    PgPoolResourceEntity entity = new PgPoolResourceEntity();
    entity.setState(PgPoolResourceState.READY);
    assertThatThrownBy(() -> entity.setState(PgPoolResourceState.DISABLED))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("READY -> DISABLED");
    assertThat(entity.getState()).isEqualTo(PgPoolResourceState.READY);
  }
}
