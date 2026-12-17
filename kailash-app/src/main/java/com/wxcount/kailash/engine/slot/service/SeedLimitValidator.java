/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedEntryCountUnsupportedException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Slf4j
public class SeedLimitValidator {

  private final SeedLimitProperties properties;
  private final ObjectMapper objectMapper;

  public SeedLimitValidator(SeedLimitProperties properties, ObjectMapper objectMapper) {
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  public long maxBytes() {
    return Math.min(properties.getMaxBytes(), SeedLimitProperties.HARD_MAX_BYTES);
  }

  public int maxEntries() {
    return Math.min(properties.getMaxEntries(), SeedLimitProperties.HARD_MAX_ENTRIES);
  }

  public long maxSpecEnvelopeBytes() {
    return Math.min(
        properties.getMaxSpecEnvelopeBytes(), SeedLimitProperties.HARD_MAX_SPEC_ENVELOPE_BYTES);
  }

  public int effectiveEntryLimit(SeedSpec seed) {
    return Math.min(maxEntries(), seed.seedEntryLimit());
  }

  public void validate(SlotSpec spec) {
    SeedSpec seed = spec.seed();
    byte[] seedJson = seed == null ? null : serialize(seed, "seed");
    byte[] specJson = serialize(spec, "spec");
    validate(
        seed,
        seedJson,
        specJson.length - (seedJson == null ? 0 : seedJson.length),
        spec.category());
  }

  public void validateProvision(SeedSpec seed) {
    if (seed == null) {
      return;
    }
    byte[] seedJson = serialize(seed, "seed");
    byte[] requestJson = serialize(new ProvisionRequest(seed), "provision request");
    validate(seed, seedJson, requestJson.length - seedJson.length, seed.category());
  }

  private void validate(SeedSpec seed, byte[] seedJson, long envelopeBytes, String category) {
    if (seed != null) {
      validateEntryCount(seed);
      long byteLimit = maxBytes();
      if (seedJson.length > byteLimit) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "seed exceeds max bytes: category="
                + seed.category()
                + ", actual="
                + seedJson.length
                + ", limit="
                + byteLimit);
      }
    }
    if (envelopeBytes < 0) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "spec envelope byte count is negative for category=" + category);
    }
    long envelopeLimit = maxSpecEnvelopeBytes();
    if (envelopeBytes > envelopeLimit) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "spec envelope exceeds max bytes: category="
              + category
              + ", actual="
              + envelopeBytes
              + ", limit="
              + envelopeLimit);
    }
  }

  private void validateEntryCount(SeedSpec seed) {
    final int actualEntries;
    try {
      actualEntries = seed.seedEntryCount();
    } catch (SeedEntryCountUnsupportedException e) {
      String message =
          "Plugin seed spec must implement seedEntryCount() during migration: "
              + seed.getClass().getName()
              + " (category="
              + seed.category()
              + ")";
      log.error("[seed-limit] {}", message, e);
      throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, message);
    }
    int entryLimit = effectiveEntryLimit(seed);
    if (actualEntries > entryLimit) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "seed exceeds max entries: category="
              + seed.category()
              + ", actual="
              + actualEntries
              + ", limit="
              + entryLimit);
    }
  }

  private byte[] serialize(Object value, String description) {
    try {
      return objectMapper.writeValueAsBytes(value);
    } catch (JacksonException e) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "seed " + description + " serialization failed");
    }
  }
}
