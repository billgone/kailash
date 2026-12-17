/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.seed")
public class SeedLimitProperties {

  public static final long HARD_MAX_BYTES = 64L * 1024 * 1024;

  public static final int HARD_MAX_ENTRIES = 10_000;

  public static final long DEFAULT_MAX_SPEC_ENVELOPE_BYTES = 1024L * 1024;

  public static final long HARD_MAX_SPEC_ENVELOPE_BYTES = 4L * 1024 * 1024;

  private long maxBytes = HARD_MAX_BYTES;
  private int maxEntries = HARD_MAX_ENTRIES;
  private long maxSpecEnvelopeBytes = DEFAULT_MAX_SPEC_ENVELOPE_BYTES;

  public long getMaxBytes() {
    return maxBytes;
  }

  public void setMaxBytes(long maxBytes) {
    this.maxBytes = maxBytes;
  }

  public int getMaxEntries() {
    return maxEntries;
  }

  public void setMaxEntries(int maxEntries) {
    this.maxEntries = maxEntries;
  }

  public long getMaxSpecEnvelopeBytes() {
    return maxSpecEnvelopeBytes;
  }

  public void setMaxSpecEnvelopeBytes(long maxSpecEnvelopeBytes) {
    this.maxSpecEnvelopeBytes = maxSpecEnvelopeBytes;
  }

  @PostConstruct
  public void validate() {
    if (maxBytes <= 0 || maxBytes > HARD_MAX_BYTES) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.seed.max-bytes must be in [1, " + HARD_MAX_BYTES + "], got: " + maxBytes);
    }
    if (maxEntries <= 0 || maxEntries > HARD_MAX_ENTRIES) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.seed.max-entries must be in [1, " + HARD_MAX_ENTRIES + "], got: " + maxEntries);
    }
    if (maxSpecEnvelopeBytes <= 0 || maxSpecEnvelopeBytes > HARD_MAX_SPEC_ENVELOPE_BYTES) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.seed.max-spec-envelope-bytes must be in [1, "
              + HARD_MAX_SPEC_ENVELOPE_BYTES
              + "], got: "
              + maxSpecEnvelopeBytes);
    }
  }
}
