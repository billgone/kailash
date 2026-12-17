/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class SnapshotQuotaGuard {

  private final SnapshotRepository snapshotRepository;
  private final UserRepository userRepository;
  private final Environment environment;

  public SnapshotQuotaGuard(
      SnapshotRepository snapshotRepository,
      UserRepository userRepository,
      Environment environment) {
    this.snapshotRepository = snapshotRepository;
    this.userRepository = userRepository;
    this.environment = environment;
  }

  public void checkQuotaOnCreate(String owner) {
    if (userRepository.findByIdForUpdate(owner).isEmpty()) {
      log.warn("[snapshot-quota] owner user row missing, skip quota check: owner={}", owner);
      return;
    }
    Integer maxPerOwner =
        environment.getProperty("kailash.snapshot.max-per-owner", Integer.class, 20);
    if (maxPerOwner != null) {
      long currentCount = snapshotRepository.countByOwner(owner);
      if (currentCount >= maxPerOwner) {
        log.warn(
            "[snapshot-quota] per-owner count quota exceeded, reject create: owner={} current={} limit={}"
                + " (kailash.snapshot.max-per-owner)",
            owner,
            currentCount,
            maxPerOwner);
        throw quotaExceeded(
            "snapshot count for owner "
                + owner
                + " reached max-per-owner limit "
                + maxPerOwner
                + " (kailash.snapshot.max-per-owner)");
      }
    }

    Long maxBytesPerOwner =
        environment.getProperty("kailash.snapshot.max-bytes-per-owner", Long.class, null);
    if (maxBytesPerOwner != null) {
      long currentBytes = snapshotRepository.sumSizeByOwner(owner);
      if (currentBytes >= maxBytesPerOwner) {
        log.warn(
            "[snapshot-quota] per-owner bytes quota exceeded, reject create: owner={} current={}"
                + " limit={} (kailash.snapshot.max-bytes-per-owner)",
            owner,
            currentBytes,
            maxBytesPerOwner);
        throw quotaExceeded(
            "snapshot payload bytes for owner "
                + owner
                + " reached max-bytes-per-owner limit "
                + maxBytesPerOwner
                + " (kailash.snapshot.max-bytes-per-owner)");
      }
    }
    Long maxTotalBytes =
        environment.getProperty(
            "kailash.snapshot.max-total-bytes", Long.class, 20L * 1024 * 1024 * 1024);
    if (maxTotalBytes != null) {
      long currentTotalBytes = snapshotRepository.sumAllSizes();
      if (currentTotalBytes >= maxTotalBytes) {
        log.warn(
            "[snapshot-quota] total bytes quota exceeded, reject create: current={} limit={}"
                + " (kailash.snapshot.max-total-bytes)",
            currentTotalBytes,
            maxTotalBytes);
        throw quotaExceeded(
            "total snapshot payload bytes reached max-total-bytes limit "
                + maxTotalBytes
                + " (kailash.snapshot.max-total-bytes)");
      }
    }
  }

  private static BadRequestException quotaExceeded(String message) {
    return new BadRequestException(
        SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED,
        message + " (delete old snapshots via DELETE /api/snapshots/{id})");
  }
}
