/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.kailash.sdk.dto.ShellSpec;

/**
 * Translator from the consumer-facing {@link MinioSlotSpec} to the new engine↔driver contract
 * parameters (privileged-execution consolidation design, 2026-10-11, §2.2).
 *
 * <p>Shell parameters (bucket/credential group/version) go into {@link ShellSpec} — the bucket has
 * already passed {@link MinioBucketSuffixValidator} at spec construction (the first whitelist
 * gate), and the translator re-validates with the same rule (no silent pass-through if construction
 * is ever loosened); the content (entries) goes into {@link MinioSeedPayload} — put with the slot's
 * group credentials in phase two.
 */
public final class MinioSpecTranslator {
  private MinioSpecTranslator() {}

  /**
   * Shell parameter translation: the bucket is re-validated and goes into {@code suffix} (null
   * passes through as null); base-class shell fields pass through (the two privilege switches have
   * no MinIO semantics and stay null).
   *
   * @throws com.wxcount.common.exception.BadRequestException if the bucket is invalid
   */
  public static ShellSpec toShellSpec(MinioSlotSpec spec) {
    String suffix =
        spec.bucket() == null ? null : MinioBucketSuffixValidator.validate(spec.bucket(), "bucket");
    return new ShellSpec(
        suffix, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  /**
   * Content translation: non-empty entries go into {@link MinioSeedPayload}; an empty seed returns
   * {@code null}.
   */
  public static MinioSeedPayload toSeedPayload(MinioSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  /**
   * Direct content translation (used by the standalone provision channel — entries are the request
   * seed as-is); an empty seed returns {@code null}.
   */
  public static MinioSeedPayload toSeedPayload(MinioSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new MinioSeedPayload(seed.entries());
  }
}
