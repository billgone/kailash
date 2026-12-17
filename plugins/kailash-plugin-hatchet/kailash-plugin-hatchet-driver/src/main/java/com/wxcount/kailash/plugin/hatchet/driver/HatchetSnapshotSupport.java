/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.hatchet.sdk.CronDto;
import com.wxcount.hatchet.sdk.HatchetClient;
import com.wxcount.hatchet.sdk.RateLimitDto;
import com.wxcount.hatchet.sdk.ScheduleBulkDeleteResult;
import com.wxcount.hatchet.sdk.ScheduleDto;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import tools.jackson.core.JacksonException;

@SuppressWarnings("PMD.CloseResource")
@Slf4j
public final class HatchetSnapshotSupport implements AutoCloseable {

  private static final int SCHEDULES_BULK_DELETE_BATCH_SIZE = 500;

  private final HatchetInstanceClients instanceClients;

  private final SlotSdkClientFactory slotClientFactory;

  private final CloseableHttpClient sharedHttpClient;

  private final SnapshotStore snapshotStore;

  @FunctionalInterface
  public interface SlotSdkClientFactory {

    HatchetClient create(String restUrl, String tenantId, String token);
  }

  public HatchetSnapshotSupport(
      SnapshotStore snapshotStore, HatchetInstanceClients instanceClients) {
    this.snapshotStore = snapshotStore;
    this.instanceClients = instanceClients;
    this.sharedHttpClient = HatchetAdminClient.newHttpClient();
    this.slotClientFactory = defaultSlotClientFactory(this.sharedHttpClient);
  }

  public HatchetSnapshotSupport(
      SnapshotStore snapshotStore,
      HatchetInstanceClients instanceClients,
      SlotSdkClientFactory slotClientFactory) {
    this.snapshotStore = snapshotStore;
    this.instanceClients = instanceClients;
    this.sharedHttpClient = null;
    this.slotClientFactory = slotClientFactory;
  }

  private static SlotSdkClientFactory defaultSlotClientFactory(CloseableHttpClient sharedHttp) {
    return (restUrl, tenantId, token) -> HatchetClient.ofRest(restUrl, tenantId, token, sharedHttp);
  }

  @Override
  public void close() {
    if (sharedHttpClient != null) {
      try {
        sharedHttpClient.close();
      } catch (IOException | RuntimeException e) {
        log.warn("[hatchet-driver] close shared http client failed: sharedHttpClient", e);
      }
    }
  }

  String takeSnapshot(ShellRequest req) {

    String tenantId = req.resourceName();
    HatchetAdminClient admin = instanceClients.adminFor(req.instance());
    HatchetAdminClient.MintedToken minted = admin.mintToken(tenantId, slugOf(req));
    HatchetClient client =
        slotClientFactory.create(restUrlOf(req.instance()), tenantId, minted.token());
    try {
      HatchetBaseline baseline =
          new HatchetBaseline(
              client.crons().list().stream().map(CronDto::id).toList(),
              client.schedules().list().stream().map(ScheduleDto::id).toList(),
              client.rateLimits().list().stream().map(RateLimitDto::key).toList());
      String ref = UUID.randomUUID().toString();
      snapshotStore.save(ref, HatchetBaselineCodec.encode(baseline));
      log.info(
          "[hatchet-driver] snapshot ok: slotId={}, tenantId={}, ref={}, crons={}, schedules={},"
              + " rateLimits={}",
          req.slotId(),
          req.resourceName(),
          ref,
          baseline.cronIds().size(),
          baseline.scheduleIds().size(),
          baseline.rateLimitKeys().size());
      return ref;
    } catch (RuntimeException e) {
      log.error(
          "[hatchet-driver] snapshot failed: slotId={}, tenantId={}",
          req.slotId(),
          req.resourceName(),
          e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    } finally {
      revokeMintedTokenQuietly(admin, minted, req.slotId());
    }
  }

  void restoreSame(ShellRequest req, String snapshotRef) {
    final HatchetBaseline baseline;
    try {
      baseline = HatchetBaselineCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED, "snapshot not found, ref=" + snapshotRef);
    } catch (JacksonException | IllegalStateException | SnapshotStoreException e) {

      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED,
          "snapshot payload corrupt or unreadable, ref=" + snapshotRef,
          e);
    }
    String tenantId = req.resourceName();
    HatchetAdminClient admin =
        instanceClients.adminFor(HatchetInstanceClients.requireShellInstance(req));

    HatchetAdminClient.MintedToken minted = admin.mintToken(tenantId, slugOf(req));
    HatchetClient client =
        slotClientFactory.create(restUrlOf(req.instance()), tenantId, minted.token());

    try (HatchetAdminSession session = admin.openSession()) {

      session.cancelInFlightRuns(tenantId);

      deleteOutsideBaseline(
          client.crons().list().stream().map(CronDto::id).toList(),
          baseline.cronIds(),
          id -> client.crons().delete(id));
      deleteSchedulesOutsideBaseline(
          client.schedules().list().stream().map(ScheduleDto::id).toList(),
          baseline.scheduleIds(),
          client);
      deleteOutsideBaseline(
          client.rateLimits().list().stream().map(RateLimitDto::key).toList(),
          baseline.rateLimitKeys(),
          key -> session.deleteRateLimit(tenantId, key));
      log.info(
          "[hatchet-driver] restore ok: slotId={}, tenantId={}, ref={}",
          req.slotId(),
          tenantId,
          snapshotRef);
    } catch (RuntimeException e) {
      log.error(
          "[hatchet-driver] restore failed: slotId={}, tenantId={}, ref={}",
          req.slotId(),
          tenantId,
          snapshotRef,
          e);

      if (e instanceof InternalErrorException iee
          && SlotErrorCode.RESTORE_FAILED.equals(iee.getErrorCode())) {
        throw iee;
      }
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    } finally {
      revokeMintedTokenQuietly(admin, minted, req.slotId());
    }
  }

  private void revokeMintedTokenQuietly(
      HatchetAdminClient admin, HatchetAdminClient.MintedToken minted, String slotId) {
    try {
      admin.revokeToken(minted.tokenId());
    } catch (RuntimeException e) {
      log.warn(
          "[hatchet-driver] revoke minted token failed (deprovision's revoke-all loop will sweep"
              + " it): slotId={}, tokenId={}",
          slotId,
          minted.tokenId(),
          e);
    }
  }

  private static void deleteOutsideBaseline(
      List<String> current, List<String> baselineIds, Consumer<String> deleter) {
    for (String id : outsideOf(current, baselineIds)) {
      deleter.accept(id);
    }
  }

  private static void deleteSchedulesOutsideBaseline(
      List<String> current, List<String> baselineIds, HatchetClient client) {
    List<String> outside = outsideOf(current, baselineIds);
    if (outside.isEmpty()) {
      return;
    }
    for (int i = 0; i < outside.size(); i += SCHEDULES_BULK_DELETE_BATCH_SIZE) {
      List<String> batch =
          outside.subList(i, Math.min(i + SCHEDULES_BULK_DELETE_BATCH_SIZE, outside.size()));
      ScheduleBulkDeleteResult result = client.schedules().bulkDelete(batch);
      if (!result.errors().isEmpty()) {
        throw new InternalErrorException(
            SlotErrorCode.RESTORE_FAILED,
            "hatchet schedules bulk-delete reported per-id errors (partial failure, succeeded ids"
                + " not compensated): "
                + result.errors());
      }
    }
  }

  private static List<String> outsideOf(List<String> current, List<String> baselineIds) {
    return current.stream().filter(id -> !baselineIds.contains(id)).toList();
  }

  private static String slugOf(ShellRequest req) {
    return "kailash-slot-" + req.slotId();
  }

  private static String restUrlOf(InstanceHandle instance) {
    return instance.managementUrl();
  }
}
