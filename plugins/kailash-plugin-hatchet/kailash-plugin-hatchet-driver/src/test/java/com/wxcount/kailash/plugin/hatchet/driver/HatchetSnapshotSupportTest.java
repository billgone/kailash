/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.hatchet.sdk.CronDto;
import com.wxcount.hatchet.sdk.CronsClient;
import com.wxcount.hatchet.sdk.HatchetClient;
import com.wxcount.hatchet.sdk.RateLimitDto;
import com.wxcount.hatchet.sdk.RateLimitsClient;
import com.wxcount.hatchet.sdk.ScheduleBulkDeleteResult;
import com.wxcount.hatchet.sdk.ScheduleDto;
import com.wxcount.hatchet.sdk.SchedulesClient;
import com.wxcount.kailash.plugin.hatchet.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HatchetSnapshotSupportTest {

  private static final String INSTANCE_NAME = "ut-hatchet";
  private static final String TENANT_ID = "uuid-1";
  private static final String SLOT_TOKEN = "eyJhbGciOiJIUzI1NiJ9.slot-token";

  private static final String TOKEN_ID = "tok-uuid-1";

  private static final String REST_URL = "http://hatchet:8888";

  private static final InstanceHandle HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "hatchet",
          null,
          "hatchet:7077",
          REST_URL,
          new SlotCredentials("admin@example.com", "secret", null),
          Map.of());

  private HatchetAdminClient admin;
  private HatchetAdminSession session;

  private InMemorySnapshotStore snapshotStore;

  private HatchetSnapshotSupport.SlotSdkClientFactory slotClientFactory;

  private HatchetClient slotClient;

  private CronsClient crons;
  private SchedulesClient schedules;
  private RateLimitsClient rateLimits;

  @BeforeEach
  void setUp() {
    admin = mock(HatchetAdminClient.class);

    session = mock(HatchetAdminSession.class);
    when(admin.openSession()).thenReturn(session);

    when(admin.mintToken(anyString(), anyString()))
        .thenReturn(new HatchetAdminClient.MintedToken(SLOT_TOKEN, TOKEN_ID));

    slotClient = mock(HatchetClient.class);
    crons = mock(CronsClient.class);
    schedules = mock(SchedulesClient.class);
    rateLimits = mock(RateLimitsClient.class);
    when(slotClient.crons()).thenReturn(crons);
    when(slotClient.schedules()).thenReturn(schedules);
    when(slotClient.rateLimits()).thenReturn(rateLimits);
    snapshotStore = new InMemorySnapshotStore();

    slotClientFactory = mock(HatchetSnapshotSupport.SlotSdkClientFactory.class);
    when(slotClientFactory.create(anyString(), anyString(), anyString())).thenReturn(slotClient);
  }

  private HatchetSnapshotSupport newSupport() {
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> admin);
    return new HatchetSnapshotSupport(snapshotStore, clients, slotClientFactory);
  }

  private static Slot acquiredSlot(String slotId) {
    return new Slot(
        slotId,
        "hatchet",
        TENANT_ID,
        null,
        null,
        new SlotCredentials(null, null, SLOT_TOKEN),
        SlotStatus.ALLOCATED,
        null,
        null,
        null,
        null,
        new InstanceDescriptor(INSTANCE_NAME, "hatchet", null, null, null, true, 0, 1, null));
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        HANDLE);
  }

  private static CronDto cron(String id, String name) {
    return new CronDto(
        new CronDto.Metadata(id, "2026-09-07T00:00:00Z", "2026-09-07T00:00:00Z"),
        TENANT_ID,
        "wv-" + id,
        "wf-" + id,
        "sample-workflow",
        "0 * * * *",
        name,
        Map.of(),
        Map.of(),
        true,
        "DEFAULT",
        null);
  }

  private static ScheduleDto schedule(String id, String name) {
    return new ScheduleDto(
        new ScheduleDto.Metadata(id, "2026-09-07T00:00:00Z", "2026-09-07T00:00:00Z"),
        TENANT_ID,
        "wv-" + id,
        "wf-" + id,
        "sample-workflow",
        "2026-12-01T00:00:00Z",
        Map.of(),
        Map.of(),
        null,
        null,
        null,
        null,
        "DEFAULT",
        null);
  }

  @Test
  void snapshot_capturesNamedEntityBaseline_tenantScopedLists() {
    when(crons.list()).thenReturn(List.of(cron("c1", "n1"), cron("c2", "n2")));
    when(schedules.list()).thenReturn(List.of(schedule("s1", "n1")));
    when(rateLimits.list()).thenReturn(List.of(new RateLimitDto("r1", 10, 60)));
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    String ref = support.takeSnapshot(shell(slot));

    verify(slotClientFactory).create(REST_URL, TENANT_ID, SLOT_TOKEN);

    HatchetBaseline b = HatchetBaselineCodec.decode(snapshotStore.load(ref));
    assertThat(b.cronIds()).containsExactly("c1", "c2");
    assertThat(b.scheduleIds()).containsExactly("s1");
    assertThat(b.rateLimitKeys()).containsExactly("r1");
  }

  @Test
  void restore_deletesNamedEntitiesOutsideBaseline_keepsInside() {
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    when(crons.list()).thenReturn(List.of(cron("c1", "n1")));
    when(schedules.list()).thenReturn(List.of(schedule("s1", "n1")));
    when(rateLimits.list()).thenReturn(List.of(new RateLimitDto("r1", 1, 1)));
    String ref = support.takeSnapshot(shell(slot));

    when(crons.list()).thenReturn(List.of(cron("c1", "n1"), cron("c2", "n2"), cron("c3", "n3")));
    when(schedules.list()).thenReturn(List.of(schedule("s1", "n1"), schedule("s2", "n2")));
    when(rateLimits.list())
        .thenReturn(List.of(new RateLimitDto("r1", 1, 1), new RateLimitDto("r2", 1, 1)));
    when(schedules.bulkDelete(List.of("s2")))
        .thenReturn(new ScheduleBulkDeleteResult(List.of("s2"), List.of()));

    support.restoreSame(shell(slot), ref);

    verify(crons).delete("c2");
    verify(crons).delete("c3");
    verify(schedules).bulkDelete(List.of("s2"));

    verify(schedules, never()).delete( anyString());

    verify(session).deleteRateLimit(TENANT_ID, "r2");

    verify(crons, never()).delete("c1");
    verify(session, never()).deleteRateLimit(eq(TENANT_ID), eq("r1"));
  }

  @Test
  void restore_schedulesNoneOutsideBaseline_noBulkDeleteCall() {
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");
    when(crons.list()).thenReturn(List.of(cron("c1", "n1")));
    when(schedules.list()).thenReturn(List.of(schedule("s1", "n1")));
    when(rateLimits.list()).thenReturn(List.of());
    String ref = support.takeSnapshot(shell(slot));

    support.restoreSame(shell(slot), ref);

    verify(schedules, never()).bulkDelete( anyList());

    verify(schedules, never()).delete( anyString());

  }

  @Test
  void restore_schedulesMoreThanBatch_splitsIntoBatches() {

    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");
    when(crons.list()).thenReturn(List.of());
    when(schedules.list()).thenReturn(List.of());
    when(rateLimits.list()).thenReturn(List.of());
    String ref = support.takeSnapshot(shell(slot));

    List<String> outside =
        java.util.stream.IntStream.rangeClosed(1, 501)
            .mapToObj(i -> "s" + i)
            .collect(java.util.stream.Collectors.toList());
    when(schedules.list())
        .thenReturn(
            outside.stream()
                .map(id -> schedule(id, "n-" + id))
                .collect(java.util.stream.Collectors.toList()));
    when(schedules.bulkDelete(anyList()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              List<String> ids = (List<String>) inv.getArgument(0);
              return new ScheduleBulkDeleteResult(ids, List.of());
            });

    support.restoreSame(shell(slot), ref);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<String>> batches =
        (ArgumentCaptor<List<String>>) (ArgumentCaptor<?>) ArgumentCaptor.forClass(List.class);
    verify(schedules, times(2)).bulkDelete(batches.capture());
    assertThat(batches.getAllValues())
        .containsExactly(outside.subList(0, 500), outside.subList(500, 501));
  }

  @Test
  void restore_schedulesBulkDeletePartialErrors_throwRESTORE_FAILED() {
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");
    when(crons.list()).thenReturn(List.of());
    when(schedules.list()).thenReturn(List.of());
    when(rateLimits.list()).thenReturn(List.of());
    String ref = support.takeSnapshot(shell(slot));

    when(schedules.list()).thenReturn(List.of(schedule("s2", "n2"), schedule("s3", "n3")));

    when(schedules.bulkDelete(List.of("s2", "s3")))
        .thenReturn(
            new ScheduleBulkDeleteResult(
                List.of("s2"), List.of(new ScheduleBulkDeleteResult.BulkError("s3", "not found"))));

    assertThatThrownBy(() -> support.restoreSame(shell(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    verify(schedules, times(1)).bulkDelete(List.of("s2", "s3"));

    verify(schedules, never()).delete( anyString());

  }

  @Test
  void restore_cancelsInflightExactlyOnce_runsHistoryUntouched() {
    when(crons.list()).thenReturn(List.of());
    when(schedules.list()).thenReturn(List.of());
    when(rateLimits.list()).thenReturn(List.of());
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");
    String ref = support.takeSnapshot(shell(slot));

    support.restoreSame(shell(slot), ref);

    verify(session, times(1)).cancelInFlightRuns(TENANT_ID);

    verify(session, never()).deleteRateLimit( anyString(), anyString());

  }

  @Test
  void restore_cancelPrecedesNamedEntityDeletion() {

    when(crons.list()).thenReturn(List.of());
    when(schedules.list()).thenReturn(List.of());
    when(rateLimits.list()).thenReturn(List.of());
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");
    String ref = support.takeSnapshot(shell(slot));

    when(crons.list()).thenReturn(List.of(cron("c2", "n2")));

    support.restoreSame(shell(slot), ref);

    InOrder ordered = inOrder(session, crons);
    ordered.verify(session, times(1)).cancelInFlightRuns(TENANT_ID);
    ordered.verify(crons).delete("c2");
  }

  @Test
  void restore_expiredRef_failFastNoFallback() {
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    assertThatThrownBy(() -> support.restoreSame(shell(slot), "nonexistent-ref"))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_corruptPayload_throwsRestoreFailed() {

    snapshotStore.save("hatchet-snap-corrupt", new byte[] {1, 2, 3});
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s-restore-corrupt");

    assertThatThrownBy(() -> support.restoreSame(shell(slot), "hatchet-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_partialFailure_throwsRESTORE_FAILED_succeededPartNotRolledBack() {

    when(crons.list()).thenReturn(List.of());
    when(schedules.list()).thenReturn(List.of());
    when(rateLimits.list()).thenReturn(List.of());
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");
    String ref = support.takeSnapshot(shell(slot));

    when(crons.list()).thenReturn(List.of(cron("c2", "n2"), cron("c3", "n3")));
    when(crons.delete("c3"))
        .thenThrow(new HatchetManagementException("delete failed: status=500", 500));

    assertThatThrownBy(() -> support.restoreSame(shell(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);

    verify(crons).delete("c2");
    verify(crons).delete("c3");

    verify(schedules, never()).bulkDelete( anyList());

    verify(session, never()).deleteRateLimit( anyString(), anyString());

  }

  @Test
  void snapshot_revokesMintedTokenInFinally_afterMainWork() {
    when(crons.list()).thenReturn(List.of(cron("c1", "n1")));
    when(schedules.list()).thenReturn(List.of(schedule("s1", "n1")));
    when(rateLimits.list()).thenReturn(List.of(new RateLimitDto("r1", 10, 60)));
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    support.takeSnapshot(shell(slot));

    verify(admin, times(1)).revokeToken(TOKEN_ID);

    InOrder ordered = inOrder(crons, admin);
    ordered.verify(crons).list();
    ordered.verify(admin).revokeToken(TOKEN_ID);
  }

  @Test
  void snapshot_baselineBuildFails_stillRevokesMintedToken() {
    when(crons.list()).thenThrow(new RuntimeException("engine unreachable"));
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    assertThatThrownBy(() -> support.takeSnapshot(shell(slot)))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.SNAPSHOT_FAILED);

    verify(admin).revokeToken(TOKEN_ID);
  }

  @Test
  void snapshot_revokeFails_warnsAndStillSucceeds() {
    when(crons.list()).thenReturn(List.of(cron("c1", "n1")));
    when(schedules.list()).thenReturn(List.of(schedule("s1", "n1")));
    when(rateLimits.list()).thenReturn(List.of(new RateLimitDto("r1", 10, 60)));
    doThrow(new RuntimeException("management plane hiccup")).when(admin).revokeToken(TOKEN_ID);
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    String ref = support.takeSnapshot(shell(slot));

    assertThat(ref).isNotBlank();
    assertThat(snapshotStore.load(ref)).isNotNull();
    verify(admin).revokeToken(TOKEN_ID);
  }

  @Test
  void restore_revokesMintedTokenInFinally_afterMainWork() {
    snapshotStore.save(
        "ref-i5",
        HatchetBaselineCodec.encode(new HatchetBaseline(List.of(), List.of(), List.of())));
    when(crons.list()).thenReturn(List.of());
    when(schedules.list()).thenReturn(List.of());
    when(rateLimits.list()).thenReturn(List.of());
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    support.restoreSame(shell(slot), "ref-i5");

    verify(admin, times(1)).revokeToken(TOKEN_ID);
    InOrder ordered = inOrder(session, admin);
    ordered.verify(session).cancelInFlightRuns(TENANT_ID);
    ordered.verify(admin).revokeToken(TOKEN_ID);
  }

  @Test
  void restore_mainWorkFails_stillRevokesMintedToken() {
    snapshotStore.save(
        "ref-i5-fail",
        HatchetBaselineCodec.encode(new HatchetBaseline(List.of(), List.of(), List.of())));
    when(crons.list()).thenReturn(List.of(cron("c2", "n2")));
    when(crons.delete("c2"))
        .thenThrow(new HatchetManagementException("delete failed: status=500", 500));
    when(schedules.list()).thenReturn(List.of());
    when(rateLimits.list()).thenReturn(List.of());
    HatchetSnapshotSupport support = newSupport();
    Slot slot = acquiredSlot("s1");

    assertThatThrownBy(() -> support.restoreSame(shell(slot), "ref-i5-fail"))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
    verify(admin).revokeToken(TOKEN_ID);
  }

  @Test
  void close_seamConstructed_nullSharedHttpClient_skippedNoThrow() {
    HatchetSnapshotSupport support = newSupport();

    assertThatCode(support::close).doesNotThrowAnyException();
  }
}
