/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.sdk.dto.SeedEntryCountUnsupportedException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SeedLimitValidatorTest {

  @JsonTypeName("seed-limit-test")
  static class TestSeed extends SeedSpec {
    @JsonProperty("entries")
    private final List<String> entries;

    @JsonCreator
    TestSeed(List<String> entries) {
      this.entries = entries;
    }

    @Override
    public String category() {
      return "seed-limit-test";
    }

    @Override
    public boolean isEmpty() {
      return entries.isEmpty();
    }

    @Override
    public int seedEntryCount() {
      return entries.size();
    }
  }

  @JsonTypeName("slot-seed-limit-test")
  static class TestSlotSpec extends SlotSpec {
    private final SeedSpec seed;
    private final String callerApp;

    TestSlotSpec(SeedSpec seed, String callerApp) {
      this.seed = seed;
      this.callerApp = callerApp;
    }

    @Override
    public String category() {
      return "seed-limit-test";
    }

    @Override
    public String resourceName(String slotId) {
      return "seed-limit-" + slotId;
    }

    @Override
    @JsonProperty("seed")
    public SeedSpec seed() {
      return seed;
    }

    @JsonProperty("callerApp")
    public String callerApp() {
      return callerApp;
    }
  }

  static final class LegacySeed extends SeedSpec {
    @Override
    public String category() {
      return "legacy-plugin";
    }

    @Override
    public boolean isEmpty() {
      return false;
    }
  }

  private final JsonMapper mapper =
      JsonMapper.builder().registerSubtypes(TestSeed.class, TestSlotSpec.class).build();

  private static TestSlotSpec spec(SeedSpec seed) {
    return new TestSlotSpec(seed, "seed-limit-test");
  }

  @Test
  void legacyPluginWithoutEntryCount_failsFast_andValidatorLogsMigrationError() {
    LegacySeed seed = new LegacySeed();
    assertThatThrownBy(seed::seedEntryCount)
        .isInstanceOf(SeedEntryCountUnsupportedException.class)
        .hasMessageContaining("seedEntryCount")
        .hasMessageContaining("LegacySeed")
        .hasMessageContaining("migrat");

    Logger logger = (Logger) LoggerFactory.getLogger(SeedLimitValidator.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      assertThatThrownBy(
              () -> new SeedLimitValidator(new SeedLimitProperties(), mapper).validate(spec(seed)))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("seedEntryCount")
          .hasMessageContaining("LegacySeed")
          .hasMessageNotContaining("secret-value");
      assertThat(appender.list)
          .anySatisfy(
              event -> {
                assertThat(event.getLevel()).isEqualTo(Level.ERROR);
                assertThat(event.getFormattedMessage())
                    .contains("seedEntryCount")
                    .contains("LegacySeed")
                    .contains("migrat");
              });
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  @Test
  void exactLimitsPass_andOneByteOrEntryFails_withoutSeedContent() {
    TestSeed seed = new TestSeed(List.of("secret-value"));
    int bytes = mapper.writeValueAsBytes(seed).length;
    SeedLimitProperties properties = new SeedLimitProperties();
    properties.setMaxBytes(bytes);
    properties.setMaxEntries(1);
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper);

    assertThatCode(() -> validator.validate(spec(seed))).doesNotThrowAnyException();

    properties.setMaxBytes(bytes - 1);
    assertThatThrownBy(() -> validator.validate(spec(seed)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("actual=" + bytes)
        .hasMessageContaining("limit=" + (bytes - 1))
        .hasMessageNotContaining("secret-value");

    properties.setMaxBytes(bytes);
    properties.setMaxEntries(0);
    assertThatThrownBy(() -> validator.validate(spec(seed)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("actual=1")
        .hasMessageContaining("limit=0");
  }

  @Test
  void defaultEntryLimit_accepts10000_andRejects10001() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper);
    assertThat(validator.maxEntries()).isEqualTo(10_000);
    assertThat(validator.maxBytes()).isEqualTo(64L * 1024 * 1024);
    assertThat(validator.maxSpecEnvelopeBytes()).isEqualTo(1024L * 1024);
    assertThatCode(() -> validator.validate(spec(new TestSeed(Collections.nCopies(10_000, "x")))))
        .doesNotThrowAnyException();
    assertThatThrownBy(
            () -> validator.validate(spec(new TestSeed(Collections.nCopies(10_001, "x")))))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("actual=10001")
        .hasMessageContaining("limit=10000");
  }

  @Test
  void specEnvelope_exactLimitPasses_andOneByteOverFails() {
    TestSeed seed = new TestSeed(List.of("secret-value"));
    int seedBytes = mapper.writeValueAsBytes(seed).length;
    int envelopeBytes = mapper.writeValueAsBytes(spec(seed)).length - seedBytes;
    SeedLimitProperties properties = new SeedLimitProperties();
    properties.setMaxSpecEnvelopeBytes(envelopeBytes);
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper);

    assertThatCode(() -> validator.validate(spec(seed))).doesNotThrowAnyException();

    properties.setMaxSpecEnvelopeBytes(envelopeBytes - 1);
    assertThatThrownBy(() -> validator.validate(spec(seed)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("spec envelope exceeds max bytes")
        .hasMessageContaining("actual=" + envelopeBytes)
        .hasMessageContaining("limit=" + (envelopeBytes - 1))
        .hasMessageNotContaining("secret-value");
  }

  @Test
  void specWithoutSeed_isStillSubjectToEnvelopeLimit() {
    SeedLimitProperties properties = new SeedLimitProperties();
    properties.setMaxSpecEnvelopeBytes(1024);
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper);
    assertThatThrownBy(() -> validator.validate(new TestSlotSpec(null, "x".repeat(2048))))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("spec envelope exceeds max bytes");
  }

  @Test
  void configuredLimitsCannotExceedGlobalHardLimits() {
    SeedLimitProperties properties = new SeedLimitProperties();
    properties.setMaxBytes(1024L * 1024 * 1024);
    properties.setMaxEntries(Integer.MAX_VALUE);
    assertThatThrownBy(properties::validate).hasMessageContaining("kailash.seed.max-bytes");
    properties.setMaxBytes(SeedLimitProperties.HARD_MAX_BYTES);
    assertThatThrownBy(properties::validate).hasMessageContaining("kailash.seed.max-entries");
    properties.setMaxEntries(SeedLimitProperties.HARD_MAX_ENTRIES);
    properties.setMaxSpecEnvelopeBytes(SeedLimitProperties.HARD_MAX_SPEC_ENVELOPE_BYTES + 1);
    assertThatThrownBy(properties::validate)
        .hasMessageContaining("kailash.seed.max-spec-envelope-bytes");
  }

  @Test
  void pluginMayOnlyTightenLimits() {
    TestSeed seed = new TestSeed(List.of("a", "b"));
    SeedLimitProperties properties = new SeedLimitProperties();
    properties.setMaxEntries(1);
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper);
    assertThatThrownBy(() -> validator.validate(spec(seed)))
        .isInstanceOf(BadRequestException.class);

    TestSeed stricter =
        new TestSeed(List.of("a", "b")) {
          @Override
          public int seedEntryLimit() {
            return 1;
          }
        };
    SeedLimitProperties global = new SeedLimitProperties();
    global.setMaxEntries(2);
    SeedLimitValidator globalValidator = new SeedLimitValidator(global, mapper);
    assertThat(globalValidator.effectiveEntryLimit(stricter)).isEqualTo(1);
    assertThatThrownBy(() -> globalValidator.validate(spec(stricter)))
        .isInstanceOf(BadRequestException.class);
  }
}
