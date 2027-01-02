/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.mockito.invocation.InvocationOnMock;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class LoopbackRepositories {

  private LoopbackRepositories() {}

  public static SlotRepository slotRepository() {
    Map<String, SlotEntity> slots = new ConcurrentHashMap<>();
    SlotRepository repository = mock(SlotRepository.class);
    when(repository.save(any(SlotEntity.class)))
        .thenAnswer(
            inv -> {
              SlotEntity entity = inv.getArgument(0);
              slots.put(entity.getSlotId(), entity);
              return entity;
            });
    when(repository.findById(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(slots.get(inv.getArgument(0, String.class))));
    when(repository.existsById(anyString()))
        .thenAnswer(inv -> slots.containsKey(inv.getArgument(0, String.class)));
    doAnswer(
            inv -> {
              slots.remove(inv.getArgument(0, String.class));
              return null;
            })
        .when(repository)
        .deleteById(anyString());
    when(repository.findAll()).thenAnswer(inv -> List.copyOf(slots.values()));
    when(repository.count()).thenAnswer(inv -> (long) slots.size());
    when(repository.countByCategory(anyString()))
        .thenAnswer(
            inv ->
                slots.values().stream()
                    .filter(e -> e.getCategory().equals(inv.getArgument(0, String.class)))
                    .count());
    when(repository.countByOwner(any()))
        .thenAnswer(
            inv ->
                slots.values().stream()
                    .filter(e -> Objects.equals(e.getOwner(), inv.getArgument(0, Long.class)))
                    .count());
    when(repository.countByInstanceNameAndPoolResourceIdIsNull(anyString(), anyString()))
        .thenAnswer(
            inv ->
                slots.values().stream()
                    .filter(
                        e ->
                            e.getCategory().equals(inv.getArgument(0, String.class))
                                && Objects.equals(
                                    e.getInstanceName(), inv.getArgument(1, String.class))
                                && e.getPoolResourceId() == null)
                    .count());

    when(repository.countByTenantIdAndProvider(anyString(), anyBoolean()))
        .thenAnswer(
            inv -> {
              String tenantId = inv.getArgument(0, String.class);
              boolean provider = inv.getArgument(1, Boolean.class);
              return slots.values().stream()
                  .filter(e -> Objects.equals(e.getTenantId(), tenantId))
                  .filter(e -> e.isProvider() == provider)
                  .count();
            });
    when(repository.findByExpiresAtLessThanOrderByExpiresAtAsc(any(Instant.class)))
        .thenAnswer(
            inv ->
                slots.values().stream()
                    .filter(e -> e.getExpiresAt().isBefore(inv.getArgument(0, Instant.class)))
                    .toList());
    when(repository.findBySlotIdForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(slots.get(inv.getArgument(0, String.class))));

    when(repository.findBySlotIdIn(any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              java.util.Collection<String> slotIds = inv.getArgument(0, java.util.Collection.class);
              return slots.values().stream().filter(e -> slotIds.contains(e.getSlotId())).toList();
            });

    when(repository.claimTransition(anyString(), any(), any(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              SlotEntity row = slots.get(inv.getArgument(0, String.class));
              SlotStatus expected = inv.getArgument(1, SlotStatus.class);
              if (row == null || row.getStatus() != expected) {
                return 0;
              }
              row.setPrevStatus(expected);
              row.setStatus(inv.getArgument(2, SlotStatus.class));
              row.setStateChangedAt(inv.getArgument(3, Instant.class));
              return 1;
            });
    when(repository.findResourceNames(anyString(), anyString()))
        .thenAnswer(
            inv ->
                slots.values().stream()
                    .filter(
                        e ->
                            e.getCategory().equals(inv.getArgument(0, String.class))
                                && Objects.equals(
                                    e.getInstanceName(), inv.getArgument(1, String.class)))
                    .map(SlotEntity::getResourceName)
                    .toList());

    when(repository.existsByCategoryAndInstanceNameAndStatusIn(anyString(), anyString(), any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              java.util.Collection<SlotStatus> statuses =
                  inv.getArgument(2, java.util.Collection.class);
              return slots.values().stream()
                  .anyMatch(
                      e ->
                          e.getCategory().equals(inv.getArgument(0, String.class))
                              && Objects.equals(
                                  e.getInstanceName(), inv.getArgument(1, String.class))
                              && statuses.contains(e.getStatus()));
            });

    when(repository.claimRelease(anyString(), any(), any(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              SlotEntity row = slots.get(inv.getArgument(0, String.class));
              @SuppressWarnings("unchecked")
              java.util.Collection<SlotStatus> transitional =
                  inv.getArgument(2, java.util.Collection.class);
              if (row == null || transitional.contains(row.getStatus())) {
                return 0;
              }
              row.setPrevStatus(row.getStatus());
              row.setStatus(inv.getArgument(1, SlotStatus.class));
              row.setStateChangedAt(inv.getArgument(3, Instant.class));
              return 1;
            });

    when(repository.guardResourceGeneration(anyString(), anyLong()))
        .thenAnswer(
            inv -> {
              SlotEntity row = slots.get(inv.getArgument(0, String.class));
              return row != null && row.getResourceGeneration() == inv.getArgument(1, Long.class)
                  ? 1
                  : 0;
            });

    when(repository.claimStuck(anyString(), any(), any(Instant.class), any(Instant.class)))
        .thenAnswer(
            inv -> {
              SlotEntity row = slots.get(inv.getArgument(0, String.class));
              Instant cutoff = inv.getArgument(2, Instant.class);
              if (row == null
                  || row.getStatus() != inv.getArgument(1, SlotStatus.class)
                  || !row.getStateChangedAt().isBefore(cutoff)) {
                return 0;
              }
              row.setStateChangedAt(inv.getArgument(3, Instant.class));
              return 1;
            });

    when(repository.findStuckTransitional(any(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              java.util.Collection<SlotStatus> states =
                  inv.getArgument(0, java.util.Collection.class);
              Instant cutoff = inv.getArgument(1, Instant.class);
              return slots.values().stream()
                  .filter(
                      e -> states.contains(e.getStatus()) && e.getStateChangedAt().isBefore(cutoff))
                  .toList();
            });

    when(repository.markFailedIfStatusIn(anyString(), any(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              SlotEntity row = slots.get(inv.getArgument(0, String.class));
              @SuppressWarnings("unchecked")
              java.util.Collection<SlotStatus> eligible =
                  inv.getArgument(1, java.util.Collection.class);
              if (row == null || !eligible.contains(row.getStatus())) {
                return 0;
              }
              row.setStatus(SlotStatus.FAILED);
              row.setPrevStatus(null);
              row.setStateChangedAt(inv.getArgument(2, Instant.class));
              return 1;
            });
    return repository;
  }

  public static SnapshotRepository snapshotRepository() {
    Map<String, SnapshotEntity> snapshots = new ConcurrentHashMap<>();
    SnapshotRepository repository = mock(SnapshotRepository.class);
    when(repository.save(any(SnapshotEntity.class)))
        .thenAnswer(
            inv -> {
              SnapshotEntity entity = inv.getArgument(0);
              snapshots.put(entity.getSnapshotId(), entity);
              return entity;
            });
    when(repository.findById(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(snapshots.get(inv.getArgument(0, String.class))));
    when(repository.findBySlotId(anyString()))
        .thenAnswer(
            inv ->
                snapshots.values().stream()
                    .filter(e -> Objects.equals(e.getSlotId(), inv.getArgument(0, String.class)))
                    .toList());
    doAnswer(
            inv -> {
              snapshots.remove(inv.getArgument(0, String.class));
              return null;
            })
        .when(repository)
        .deleteById(anyString());
    doAnswer(
            inv -> {
              String slotId = inv.getArgument(0, String.class);
              snapshots.values().removeIf(e -> Objects.equals(e.getSlotId(), slotId));
              return null;
            })
        .when(repository)
        .deleteBySlotId(anyString());
    return repository;
  }

  public static InstanceRepository instanceRepository() {
    Map<String, InstanceEntity> rows = new ConcurrentHashMap<>();
    AtomicLong idGenerator = new AtomicLong();
    InstanceRepository repository = mock(InstanceRepository.class);
    when(repository.save(any(InstanceEntity.class)))
        .thenAnswer(
            inv -> {
              InstanceEntity entity = inv.getArgument(0);
              InstanceEntity existing = rows.get(keyOf(entity.getCategory(), entity.getName()));
              if (entity.getId() == null) {

                entity.setId(existing == null ? idGenerator.incrementAndGet() : existing.getId());
              }
              rows.put(keyOf(entity.getCategory(), entity.getName()), entity);
              return entity;
            });
    when(repository.findByCategoryAndName(anyString(), anyString()))
        .thenAnswer(inv -> Optional.ofNullable(rows.get(key(inv))));
    when(repository.findByCategoryAndNameForUpdate(anyString(), anyString()))
        .thenAnswer(inv -> Optional.ofNullable(rows.get(key(inv))));
    when(repository.findAll()).thenAnswer(inv -> List.copyOf(rows.values()));
    doAnswer(
            inv -> {
              rows.remove(key(inv));
              return null;
            })
        .when(repository)
        .deleteByCategoryAndName(anyString(), anyString());
    when(repository.findByCategory(anyString())).thenAnswer(inv -> rowsOfCategory(rows, inv));
    when(repository.findByCategoryForUpdate(anyString()))
        .thenAnswer(inv -> rowsOfCategory(rows, inv));
    when(repository.markAgentDown(anyString(), anyString(), anyString(), any(Instant.class), any()))
        .thenAnswer(
            inv -> {
              InstanceEntity entity = rows.get(key(inv));

              if (entity == null
                  || !inv.getArgument(2, String.class).equals(entity.getAgentId())
                  || !entity.isHealthy()) {
                return 0;
              }
              entity.setHealthy(false);
              entity.setLastProbeAt(inv.getArgument(3, Instant.class));
              entity.setLastProbeDetail(inv.getArgument(4, String.class));
              entity.setProbeFailures(0);
              entity.setDownSince(inv.getArgument(3, Instant.class));
              return 1;
            });
    when(repository.markAgentDownStaleDetail(
            anyString(), anyString(), anyString(), any(Instant.class), anyString()))
        .thenAnswer(
            inv -> {
              InstanceEntity entity = rows.get(key(inv));

              if (entity == null
                  || !inv.getArgument(2, String.class).equals(entity.getAgentId())
                  || entity.isHealthy()
                  || entity.getDownSince() != null) {
                return 0;
              }
              entity.setLastProbeDetail(inv.getArgument(4, String.class));
              entity.setDownSince(inv.getArgument(3, Instant.class));
              return 1;
            });
    when(repository.updateAgentHealthGuarded(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            any(),
            anyInt(),
            anyBoolean(),
            anyInt()))
        .thenAnswer(
            inv -> {
              InstanceEntity entity = rows.get(key(inv));

              if (entity == null
                  || !inv.getArgument(2, String.class).equals(entity.getAgentId())
                  || entity.isHealthy() != inv.getArgument(6, Boolean.class)
                  || entity.getProbeFailures() != inv.getArgument(7, Integer.class)) {
                return 0;
              }
              entity.setHealthy(false);
              entity.setLastProbeAt(inv.getArgument(3, Instant.class));
              entity.setLastProbeDetail(inv.getArgument(4, String.class));
              entity.setProbeFailures(inv.getArgument(5, Integer.class));
              return 1;
            });
    when(repository.updateAgentHealthRecovered(
            anyString(),
            anyString(),
            anyString(),
            any(Instant.class),
            any(),
            anyInt(),
            anyBoolean(),
            anyInt()))
        .thenAnswer(
            inv -> {
              InstanceEntity entity = rows.get(key(inv));

              if (entity == null
                  || !inv.getArgument(2, String.class).equals(entity.getAgentId())
                  || entity.isHealthy() != inv.getArgument(6, Boolean.class)
                  || entity.getProbeFailures() != inv.getArgument(7, Integer.class)) {
                return 0;
              }
              entity.setHealthy(true);
              entity.setLastProbeAt(inv.getArgument(3, Instant.class));
              entity.setLastProbeDetail(inv.getArgument(4, String.class));
              entity.setProbeFailures(inv.getArgument(5, Integer.class));
              entity.setDownSince(null);
              return 1;
            });
    return repository;
  }

  public static PgPoolResourceRepository pgPoolResourceRepository() {
    Map<String, PgPoolResourceEntity> rows = new ConcurrentHashMap<>();
    PgPoolResourceRepository repository = mock(PgPoolResourceRepository.class);
    when(repository.save(any(PgPoolResourceEntity.class)))
        .thenAnswer(
            inv -> {
              PgPoolResourceEntity entity = inv.getArgument(0);
              rows.put(entity.getId(), entity);
              return entity;
            });
    when(repository.findById(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(rows.get(inv.getArgument(0, String.class))));
    when(repository.findByIdForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(rows.get(inv.getArgument(0, String.class))));
    when(repository.existsByInstanceName(anyString()))
        .thenAnswer(
            inv ->
                rows.values().stream()
                    .anyMatch(
                        e ->
                            Objects.equals(e.getInstanceName(), inv.getArgument(0, String.class))));
    when(repository.countByInstanceName(anyString()))
        .thenAnswer(
            inv ->
                rows.values().stream()
                    .filter(
                        e -> Objects.equals(e.getInstanceName(), inv.getArgument(0, String.class)))
                    .count());
    when(repository.countByInstanceNameAndStateNot(anyString(), any(PgPoolResourceState.class)))
        .thenAnswer(
            inv ->
                rows.values().stream()
                    .filter(
                        e -> Objects.equals(e.getInstanceName(), inv.getArgument(0, String.class)))
                    .filter(e -> e.getState() != inv.getArgument(1, PgPoolResourceState.class))
                    .count());
    when(repository.countLeasedByInstanceName(anyString()))
        .thenAnswer(
            inv ->
                rows.values().stream()
                    .filter(
                        e -> Objects.equals(e.getInstanceName(), inv.getArgument(0, String.class)))
                    .filter(
                        e ->
                            e.getState() != PgPoolResourceState.READY
                                && e.getState() != PgPoolResourceState.DISCARDING)
                    .count());
    when(repository.claimReady(anyString(), any(Instant.class)))
        .thenAnswer(
            inv -> {
              AtomicInteger claimed = new AtomicInteger();
              rows.compute(
                  inv.getArgument(0, String.class),
                  (id, entity) -> {
                    if (entity == null || entity.getState() != PgPoolResourceState.READY) {
                      return entity;
                    }
                    entity.setState(PgPoolResourceState.IN_USE);
                    entity.setLastUsedAt(inv.getArgument(1, Instant.class));
                    entity.setUpdatedAt(inv.getArgument(1, Instant.class));
                    claimed.set(1);
                    return entity;
                  });
              return claimed.get();
            });
    return repository;
  }

  public static CategoryEnablementRepository categoryEnablementRepository() {
    Map<String, Boolean> overrides = new ConcurrentHashMap<>();
    CategoryEnablementRepository repository = mock(CategoryEnablementRepository.class);
    when(repository.findEnabled(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(overrides.get(inv.getArgument(0, String.class))));
    doAnswer(
            inv -> {
              overrides.put(inv.getArgument(0, String.class), inv.getArgument(1, Boolean.class));
              return null;
            })
        .when(repository)
        .saveOverride(anyString(), anyBoolean());
    doAnswer(
            inv -> {
              overrides.remove(inv.getArgument(0, String.class));
              return null;
            })
        .when(repository)
        .deleteOverride(anyString());
    return repository;
  }

  private static List<InstanceEntity> rowsOfCategory(
      Map<String, InstanceEntity> rows, InvocationOnMock inv) {
    String category = inv.getArgument(0, String.class);
    return rows.values().stream()
        .filter(e -> e.getCategory().equals(category))
        .sorted(Comparator.comparing(InstanceEntity::getName))
        .toList();
  }

  private static final char KEY_SEPARATOR = '\u0000';

  private static String keyOf(String category, String name) {
    return category + KEY_SEPARATOR + name;
  }

  private static String key(InvocationOnMock inv) {
    return keyOf(inv.getArgument(0, String.class), inv.getArgument(1, String.class));
  }
}
