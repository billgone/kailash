/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.pool.PoolMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.pool.model.PoolCountProjection;
import com.wxcount.kailash.engine.pool.model.PoolWaitProjection;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.PgPoolInstanceView;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PoolAdminAccessTest {

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  void rootListReturnsCapacityCountsOldestWaitAndSanitizedError() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    PoolPrewarmService prewarm = mock(PoolPrewarmService.class);
    InstanceService instances = mock(InstanceService.class);
    InstanceEntity instance = new InstanceEntity();
    instance.setName("pg-a");
    instance.setCategory("postgresql");
    instance.setCapacity(50);
    instance.setPoolCapacity(2);
    when(instances.findInstances("postgresql")).thenReturn(List.of(instance));
    PoolCountProjection count = mock(PoolCountProjection.class);
    when(count.getInstanceName()).thenReturn("pg-a");
    when(count.getState()).thenReturn(PgPoolResourceState.READY);
    when(count.getResourceCount()).thenReturn(2L);
    when(prewarm.resourceCounts()).thenReturn(List.of(count));
    PoolWaitProjection wait = mock(PoolWaitProjection.class);
    when(wait.getInstanceName()).thenReturn("pg-a");
    when(wait.getState()).thenReturn(PgPoolResourceState.RECYCLING);
    when(wait.getMinWaitSince()).thenReturn(Instant.now().minusSeconds(5));
    when(prewarm.oldestWaits()).thenReturn(List.of(wait));
    PgPoolResourceEntity failed = new PgPoolResourceEntity();
    failed.setLastError("InternalErrorException:SQLSTATE=42501");
    failed.setUpdatedAt(Instant.now());
    when(prewarm.findByInstanceName("pg-a")).thenReturn(List.of(failed));
    PoolFacade facade = facade(prewarm, instances);

    List<PgPoolInstanceView> views = facade.listPgPoolResources();

    assertThat(views).hasSize(1);
    PgPoolInstanceView view = views.getFirst();
    assertThat(view.instanceName()).isEqualTo("pg-a");
    assertThat(view.capacity()).isEqualTo(50);
    assertThat(view.poolCapacity()).isEqualTo(2);
    assertThat(view.stateCounts()).containsEntry("READY", 2L);
    assertThat(view.oldestWaitSeconds()).isGreaterThanOrEqualTo(5.0);
    assertThat(view.lastError()).isEqualTo("InternalErrorException:SQLSTATE=42501");
  }

  @Test
  void rootListReturnsNullOldestWaitWhenNoResourceIsWaiting() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    PoolPrewarmService prewarm = mock(PoolPrewarmService.class);
    InstanceService instances = mock(InstanceService.class);
    InstanceEntity instance = new InstanceEntity();
    instance.setName("pg-a");
    instance.setCategory("postgresql");
    instance.setCapacity(50);
    instance.setPoolCapacity(2);
    when(instances.findInstances("postgresql")).thenReturn(List.of(instance));
    when(prewarm.resourceCounts()).thenReturn(List.of());
    when(prewarm.oldestWaits()).thenReturn(List.of());
    when(prewarm.findByInstanceName("pg-a")).thenReturn(List.of());

    PgPoolInstanceView view = facade(prewarm, instances).listPgPoolResources().getFirst();

    assertThat(view.oldestWaitSeconds()).isNull();
    assertThat(view.stateCounts()).isEmpty();
  }

  @Test
  void nonRootListIsForbidden() {
    AuthContext.set("u2", "user", UserRole.USER);
    PoolFacade facade = facade(mock(PoolPrewarmService.class), mock(InstanceService.class));

    assertThatThrownBy(facade::listPgPoolResources).isInstanceOf(ForbiddenException.class);
  }

  @Test
  void adminDiscardMissingResourceIsNotFound() {
    AuthContext.set("u1", "root", UserRole.ROOT);
    PoolPrewarmService prewarm = mock(PoolPrewarmService.class);
    when(prewarm.findById("missing")).thenReturn(Optional.empty());
    PoolFacade facade = facade(prewarm, mock(InstanceService.class));

    assertThatThrownBy(() -> facade.discardAsAdminInTransaction("missing", "root"))
        .isInstanceOf(NotFoundException.class)
        .hasMessageContaining("pool resource not found: missing");
  }

  private static PoolFacade facade(PoolPrewarmService prewarm, InstanceService instances) {
    return new PoolFacade(
        prewarm, instances, null, new PoolProperties(), null, null, mock(PoolMetrics.class), null);
  }
}
