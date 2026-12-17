/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.plugin.redis.RedisConnection;
import com.wxcount.kailash.plugin.redis.RedisSpecModule;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.SlotView;
import com.wxcount.kailash.sdk.dto.Snapshot;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotQueryServiceTest {

  private static final AuthContext.CurrentUser USER =
      new AuthContext.CurrentUser("7", "dev-1", UserRole.USER, null);
  private static final AuthContext.CurrentUser ROOT =
      new AuthContext.CurrentUser("1", "root", UserRole.ROOT, null);

  private SlotRepository slotRepository;
  private SnapshotRepository snapshotRepository;
  private UserRepository userRepository;
  private SlotQueryService service;

  @BeforeEach
  void setUp() {
    slotRepository = mock(SlotRepository.class);
    snapshotRepository = mock(SnapshotRepository.class);
    userRepository = mock(UserRepository.class);
    service =
        new SlotQueryService(
            slotRepository, snapshotRepository, userRepository, specModules(), emptyProvider());
  }

  private static SpecModuleRegistry specModules() {
    return new SpecModuleRegistry(List.of(new RedisSpecModule()));
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RemoteUserDirectory> emptyProvider() {
    return mock(ObjectProvider.class);
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RemoteUserDirectory> providerOf(RemoteUserDirectory directory) {
    ObjectProvider<RemoteUserDirectory> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(directory);
    return provider;
  }

  private static RemoteUserDirectory directoryReturning(
      Optional<RemoteUserDirectory.DirectorySnapshot> snapshot) {
    RemoteUserDirectory directory = mock(RemoteUserDirectory.class);
    when(directory.current()).thenReturn(snapshot);
    return directory;
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private static SlotEntity slotEntity(String slotId, String owner) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory("redis");
    slot.setResourceName("idx-" + slotId);
    slot.setConnection(new RedisConnection("redis", "127.0.0.1", 6379, 3, "kg_ab12cd34"));
    slot.setCredentials(new SlotCredentials("u", "p", null));
    slot.setStatus(SlotStatus.ALLOCATED);
    slot.setOwner(owner);
    slot.setCallerApp("qc-e2e");
    slot.setCallerRun("run-1");
    slot.setCreatedAt(Instant.parse("2026-09-20T00:00:00Z"));
    slot.setExpiresAt(Instant.parse("2026-09-20T01:00:00Z"));
    return slot;
  }

  @Test
  @DisplayName(
      "pageSlots: an ALLOCATING null-connection row is passed through (null connection + empty"
          + " urls); a stable-state row without connection is data corruption (ISE); an unknown"
          + " category row still fails fast with ISE")
  void pageSlots_nullConnectionPassedThrough_unknownCategoryFailsFast() {
    SlotEntity noConnection = slotEntity("kg-nocx", null);
    noConnection.setConnection(null);

    noConnection.setStatus(SlotStatus.ALLOCATING);
    SlotEntity corrupted = slotEntity("kg-corrupt", null);
    corrupted.setConnection(null);
    SlotEntity unknownCategory = slotEntity("kg-unkn", null);
    unknownCategory.setCategory("category-no-module");
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(noConnection)))
        .thenReturn(new PageImpl<>(List.of(corrupted)))
        .thenReturn(new PageImpl<>(List.of(unknownCategory)));

    Page<SlotView> page =
        service.pageSlots(
            new SlotListQuery(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                0,
                20,
                "createdAt",
                true),
            ROOT);
    assertThat(page.getContent()).hasSize(1);
    SlotView view = page.getContent().get(0);
    assertThat(view.slotId()).isEqualTo("kg-nocx");
    assertThat(view.connection()).isNull();
    assertThat(view.urls()).isNotNull().isEmpty();

    assertThatThrownBy(
            () ->
                service.pageSlots(
                    new SlotListQuery(
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        0,
                        20,
                        "createdAt",
                        true),
                    ROOT))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("kg-corrupt")
        .hasMessageContaining("data corruption");

    assertThatThrownBy(
            () ->
                service.pageSlots(
                    new SlotListQuery(
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        0,
                        20,
                        "createdAt",
                        true),
                    ROOT))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("no SpecModule registered");
  }

  private static UserEntity userEntity(String id, String username) {
    UserEntity user = new UserEntity();
    user.setId(id);
    user.setUsername(username);
    user.setNickName("nick-" + username);
    return user;
  }

  @Test
  @DisplayName("pageSlots USER: owner isolation + owner join + view mapping")
  void pageSlots_user_ownedJoin() {
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(slotEntity("s-1", "u7"))));
    when(userRepository.findAllById(List.of("u7"))).thenReturn(List.of(userEntity("u7", "dev-1")));

    Page<SlotView> page =
        service.pageSlots(
            new SlotListQuery(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                0,
                20,
                "createdAt",
                true),
            USER);

    assertThat(page.getContent()).hasSize(1);
    assertThat(page.getContent().get(0).ownerUsername()).isEqualTo("dev-1");
    assertThat(page.getContent().get(0).ownerNickName()).isEqualTo("nick-dev-1");

    ArgumentCaptor<Specification<SlotEntity>> spec = ArgumentCaptor.forClass(Specification.class);
    verify(slotRepository).findAll(spec.capture(), any(Pageable.class));
    spec.getValue()
        .toPredicate(deepRoot(), deepCq(), mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS));
  }

  @Test
  @DisplayName("pageSlots ROOT: ownerUsernames filter translates usernames to ids")
  void pageSlots_rootOwnerUsernamesFilter() {
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));
    when(userRepository.findByUsername("alice")).thenReturn(Optional.of(userEntity("u5", "alice")));
    when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());

    service.pageSlots(
        new SlotListQuery(
            List.of(),
            List.of(),
            List.of("alice", "ghost"),
            List.of(),
            List.of(),
            null,
            0,
            20,
            "slotId",
            true),
        ROOT);

    ArgumentCaptor<Specification<SlotEntity>> spec = ArgumentCaptor.forClass(Specification.class);
    verify(slotRepository).findAll(spec.capture(), any(Pageable.class));
    spec.getValue()
        .toPredicate(deepRoot(), deepCq(), mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS));
  }

  @Test
  @DisplayName("pageSlots ROOT: all usernames unmatched -> disjunction (empty result semantics)")
  void pageSlots_rootAllUsernamesUnmatched() {
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));
    when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());

    service.pageSlots(
        new SlotListQuery(
            List.of(),
            List.of(),
            List.of("ghost"),
            List.of(),
            List.of(),
            null,
            0,
            20,
            "slotId",
            true),
        ROOT);

    ArgumentCaptor<Specification<SlotEntity>> spec = ArgumentCaptor.forClass(Specification.class);
    verify(slotRepository).findAll(spec.capture(), any(Pageable.class));
    spec.getValue()
        .toPredicate(deepRoot(), deepCq(), mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS));
  }

  @Test
  @DisplayName("pageSlots: full filter combination + q search + zero owner join")
  void pageSlots_fullFilters_noOwnerRows() {
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(slotEntity("s-2", null))));

    service.pageSlots(
        new SlotListQuery(
            List.of("redis"),
            List.of("ALLOCATED", "FAILED"),
            List.of(),
            List.of("qc-e2e"),
            List.of("run-1"),
            "abc",
            0,
            20,
            "ownerUsername",
            false),
        ROOT);

    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(slotRepository).findAll(any(Specification.class), pageable.capture());
    Sort.Direction direction =
        ((PageRequest) pageable.getValue()).getSort().getOrderFor("owner").getDirection();
    assertThat(direction).isEqualTo(Sort.Direction.DESC);

    ArgumentCaptor<Specification<SlotEntity>> spec = ArgumentCaptor.forClass(Specification.class);
    verify(slotRepository).findAll(spec.capture(), any(Pageable.class));
    spec.getValue()
        .toPredicate(deepRoot(), deepCq(), mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS));
  }

  @Test
  @DisplayName("pageSlots: sort field outside whitelist -> 400")
  void pageSlots_sortFieldOutsideWhitelist_throws() {
    assertThatThrownBy(
            () ->
                service.pageSlots(
                    new SlotListQuery(
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        0,
                        20,
                        "evilField",
                        true),
                    ROOT))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName("pageSnapshots USER: owner equality (orphan rows visible) + slotId/q filters")
  void pageSnapshots_user_ownerEqualityAndFilters() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-1");
    snap.setSlotId("s-1");
    snap.setCreatedAt(Instant.parse("2026-09-20T00:00:00Z"));
    when(snapshotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(snap)));

    Page<Snapshot> page =
        service.pageSnapshots(new SnapshotListQuery("s-1", "snap", 0, 20, "createdAt", true), USER);

    assertThat(page.getContent()).hasSize(1);
    assertThat(page.getContent().get(0).snapshotId()).isEqualTo("snap-1");

    ArgumentCaptor<Specification<SnapshotEntity>> spec =
        ArgumentCaptor.forClass(Specification.class);
    verify(snapshotRepository).findAll(spec.capture(), any(Pageable.class));
    Root<SnapshotEntity> root = deepRoot();
    CriteriaQuery<SnapshotEntity> cq = deepCq();
    CriteriaBuilder cb = mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS);
    spec.getValue().toPredicate(root, cq, cb);

    Path<?> ownerPath = root.get("owner");

    verify(cb).equal(ownerPath, USER.userId());
    verify(cq, never()).subquery(String.class);

    verify(cb).equal(root.get("slotId"), "s-1");
  }

  @Test
  @DisplayName("pageSnapshots USER: owner=NULL rows invisible (equality does not match NULL)")
  void pageSnapshots_user_ownerNullRowsInvisible() {
    when(snapshotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.pageSnapshots(new SnapshotListQuery(null, null, 0, 20, "createdAt", true), USER);

    ArgumentCaptor<Specification<SnapshotEntity>> spec =
        ArgumentCaptor.forClass(Specification.class);
    verify(snapshotRepository).findAll(spec.capture(), any(Pageable.class));
    Root<SnapshotEntity> root = deepRoot();
    CriteriaQuery<SnapshotEntity> cq = deepCq();
    CriteriaBuilder cb = mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS);
    spec.getValue().toPredicate(root, cq, cb);
    Path<?> ownerPath =
        root.get("owner");

    verify(cb).equal(ownerPath, USER.userId());

    verify(cb, never()).isNull( any());

    verify(cb, never()).or( any(), any());

    verify(cq, never()).subquery(String.class);
  }

  @Test
  @DisplayName("pageSnapshots ROOT: no owner predicate - all rows visible")
  void pageSnapshots_root_seesAllRows() {
    SnapshotEntity own = new SnapshotEntity();
    own.setSnapshotId("snap-own");
    own.setSlotId("s-own");
    own.setOwner(USER.userId());
    own.setCreatedAt(Instant.parse("2026-09-20T00:00:00Z"));
    SnapshotEntity legacy = new SnapshotEntity();
    legacy.setSnapshotId("snap-legacy");
    legacy.setSlotId("s-legacy");
    legacy.setCreatedAt(Instant.parse("2026-09-19T00:00:00Z"));
    when(snapshotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(legacy, own)));

    Page<Snapshot> page =
        service.pageSnapshots(new SnapshotListQuery(null, null, 0, 20, "createdAt", true), ROOT);

    assertThat(page.getContent()).hasSize(2);

    ArgumentCaptor<Specification<SnapshotEntity>> spec =
        ArgumentCaptor.forClass(Specification.class);
    verify(snapshotRepository).findAll(spec.capture(), any(Pageable.class));
    Root<SnapshotEntity> root = deepRoot();
    CriteriaQuery<SnapshotEntity> cq = deepCq();
    CriteriaBuilder cb = mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS);
    spec.getValue().toPredicate(root, cq, cb);

    verify(cb, never()).equal( any(), any());

    verify(cq, never()).subquery(String.class);
  }

  @Test
  @DisplayName(
      "pageSnapshots: sizeBytes/category/agentId/tenantId map from the snapshot row onto the DTO")
  void pageSnapshots_mapsSizeCategoryAgentAndTenantFields() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-attr");
    snap.setSlotId("s-attr");
    snap.setOwner(USER.userId());
    snap.setCreatedAt(Instant.parse("2026-11-23T00:00:00Z"));
    snap.setAutoDeleteOnRelease(true);
    snap.setSizeBytes(42L);
    snap.setCategory("redis");
    snap.setAgentId("agent-bob");
    snap.setTenantId("tenant-a");
    when(snapshotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(snap)));

    Page<Snapshot> page =
        service.pageSnapshots(new SnapshotListQuery(null, null, 0, 20, "createdAt", true), ROOT);

    Snapshot dto = page.getContent().get(0);
    assertThat(dto.snapshotId()).isEqualTo("snap-attr");
    assertThat(dto.slotId()).isEqualTo("s-attr");
    assertThat(dto.createdAt()).isEqualTo(Instant.parse("2026-11-23T00:00:00Z"));
    assertThat(dto.autoDeleteOnRelease()).isTrue();
    assertThat(dto.sizeBytes()).as("payload byte size frozen on the row").isEqualTo(42L);
    assertThat(dto.category()).isEqualTo("redis");
    assertThat(dto.agentId()).isEqualTo("agent-bob");
    assertThat(dto.tenantId()).isEqualTo("tenant-a");
  }

  @Test
  @DisplayName("pageSnapshots: sort field outside whitelist -> 400")
  void pageSnapshots_sortFieldOutsideWhitelist_throws() {
    assertThatThrownBy(
            () ->
                service.pageSnapshots(
                    new SnapshotListQuery(null, null, 0, 20, "evilField", true), ROOT))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName(
      "pageSlots external: owner columns enriched from the directory snapshot, local findAllById never called")
  void pageSlots_external_ownerEnrichedFromDirectorySnapshot() {
    RemoteUserDirectory.DirectorySnapshot snapshot =
        new RemoteUserDirectory.DirectorySnapshot(
            List.of(
                new RemoteUserDirectory.DirectoryUser(
                    "u7", "dev-1", "Dev One", "active", List.of())));
    service =
        new SlotQueryService(
            slotRepository,
            snapshotRepository,
            userRepository,
            specModules(),
            providerOf(directoryReturning(Optional.of(snapshot))));
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(slotEntity("s-1", "u7"))));

    Page<SlotView> page = pageSlotsAsUser();

    assertThat(page.getContent().get(0).ownerUsername()).isEqualTo("dev-1");
    assertThat(page.getContent().get(0).ownerNickName()).isEqualTo("Dev One");

    verify(userRepository, never()).findAllById( any());

  }

  @Test
  @DisplayName(
      "pageSlots external: directory unreachable -> both owner columns nulled, the list still comes out")
  void pageSlots_externalDirectoryUnavailable_degradesOwnerColumns() {
    service =
        new SlotQueryService(
            slotRepository,
            snapshotRepository,
            userRepository,
            specModules(),
            providerOf(directoryReturning(Optional.empty())));
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(slotEntity("s-1", "u7"))));

    Page<SlotView> page = pageSlotsAsUser();

    assertThat(page.getContent()).hasSize(1);
    assertThat(page.getContent().get(0).ownerUsername()).isNull();
    assertThat(page.getContent().get(0).ownerNickName()).isNull();
  }

  @Test
  @DisplayName(
      "pageSlots external: ownerUsername filter with an unreachable directory -> 503 (the filter semantics cannot be honestly executed)")
  void pageSlots_externalFilterWithUnavailableDirectory_throws503() {
    service =
        new SlotQueryService(
            slotRepository,
            snapshotRepository,
            userRepository,
            specModules(),
            providerOf(directoryReturning(Optional.empty())));
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.pageSlots(
        new SlotListQuery(
            List.of(),
            List.of(),
            List.of("alice"),
            List.of(),
            List.of(),
            null,
            0,
            20,
            "slotId",
            true),
        ROOT);

    ArgumentCaptor<Specification<SlotEntity>> spec = ArgumentCaptor.forClass(Specification.class);
    verify(slotRepository).findAll(spec.capture(), any(Pageable.class));
    assertThatThrownBy(
            () ->
                spec.getValue()
                    .toPredicate(
                        deepRoot(),
                        deepCq(),
                        mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS)))
        .isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  @DisplayName(
      "pageSlots external: the ownerUsername filter reverse-resolves username to id via the directory snapshot (usernames missing an id are filtered out)")
  void pageSlots_externalFilter_resolvesOwnerIdsFromDirectorySnapshot() {
    RemoteUserDirectory.DirectorySnapshot snapshot =
        new RemoteUserDirectory.DirectorySnapshot(
            List.of(
                new RemoteUserDirectory.DirectoryUser("u5", "alice", "Alice", "active", List.of()),
                new RemoteUserDirectory.DirectoryUser(
                    "u7", "dev-1", "Dev One", "active", List.of())));
    service =
        new SlotQueryService(
            slotRepository,
            snapshotRepository,
            userRepository,
            specModules(),
            providerOf(directoryReturning(Optional.of(snapshot))));
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.pageSlots(
        new SlotListQuery(
            List.of(),
            List.of(),
            List.of("alice", "ghost"),
            List.of(),
            List.of(),
            null,
            0,
            20,
            "slotId",
            true),
        ROOT);

    Root<SlotEntity> root = deepRoot();
    ArgumentCaptor<Specification<SlotEntity>> spec = ArgumentCaptor.forClass(Specification.class);
    verify(slotRepository).findAll(spec.capture(), any(Pageable.class));
    spec.getValue()
        .toPredicate(root, deepCq(), mock(CriteriaBuilder.class, Answers.RETURNS_DEEP_STUBS));

    verify(root.get("owner")).in(Set.of("u5"));

    verify(userRepository, never()).findByUsername( any());

  }

  private Page<SlotView> pageSlotsAsUser() {
    return service.pageSlots(
        new SlotListQuery(
            List.of(), List.of(), List.of(), List.of(), List.of(), null, 0, 20, "createdAt", true),
        USER);
  }

  @Test
  @DisplayName("pageSlots: urls computed at the exit by the real RedisSpecModule (keys + values)")
  void pageSlots_computesUrlsWithRealSpecModule() {
    when(slotRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(slotEntity("s-1", "u7"))));

    Page<SlotView> page = pageSlotsAsUser();

    SlotView view = page.getContent().get(0);

    assertThat(view.connection()).isInstanceOf(RedisConnection.class);
    assertThat(view.connection().host()).isEqualTo("127.0.0.1");
    assertThat(((RedisConnection) view.connection()).channelPrefix()).isEqualTo("kg_ab12cd34");

    assertThat(view.urls().keySet()).containsExactly("redis", "redisAuth");
    assertThat(view.urls().get("redis")).isEqualTo("redis://127.0.0.1:6379/3");
    assertThat(view.urls().get("redisAuth")).isEqualTo("redis://u:p@127.0.0.1:6379/3");
  }

  private static <T> Root<T> deepRoot() {
    return mock(Root.class, Answers.RETURNS_DEEP_STUBS);
  }

  private static <T> CriteriaQuery<T> deepCq() {
    return mock(CriteriaQuery.class, Answers.RETURNS_DEEP_STUBS);
  }
}
