/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupEntity;
import com.wxcount.kailash.engine.slot.repository.CredentialGroupRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

public final class ServiceTestStubs {

  private ServiceTestStubs() {}

  public static CredentialGroupRepository credentialGroupRepository() {
    CredentialGroupRepository repository =
        org.mockito.Mockito.mock(CredentialGroupRepository.class);
    AtomicReference<CredentialGroupEntity> saved = new AtomicReference<>();
    org.mockito.Mockito.lenient()
        .when(repository.findById(org.mockito.ArgumentMatchers.anyLong()))
        .thenAnswer(invocation -> Optional.ofNullable(saved.get()));
    org.mockito.Mockito.lenient()
        .when(repository.findByIdForUpdate(org.mockito.ArgumentMatchers.anyLong()))
        .thenAnswer(invocation -> Optional.ofNullable(saved.get()));
    org.mockito.Mockito.lenient()
        .when(
            repository.saveAndFlush(org.mockito.ArgumentMatchers.any(CredentialGroupEntity.class)))
        .thenAnswer(
            invocation -> {
              CredentialGroupEntity group = invocation.getArgument(0);
              group.setId(1L);
              saved.set(group);
              return group;
            });
    return repository;
  }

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
