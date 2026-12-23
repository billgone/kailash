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
import com.wxcount.common.exception.UnprocessableEntityException;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedEntryCountUnsupportedException;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SeedLimitValidatorTest {

  private static final int LIMIT = JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES;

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

  @JsonTypeName("seed-limit-test")
  record TestPayload(@JsonProperty("entries") List<String> entries) implements SeedPayload {}

  @JsonTypeName("seed-limit-test")
  static class TestConnection extends ResourceConnection {
    TestConnection() {
      super("postgresql", "localhost", 5432);
    }

    @Override
    public String category() {
      return "seed-limit-test";
    }
  }

  @JsonTypeName("seed-limit-test")
  static class BrokenConnection extends ResourceConnection {
    BrokenConnection() {
      super("postgresql", "localhost", 5432);
    }

    @Override
    public String category() {
      return "seed-limit-test";
    }

    @Override
    public String scheme() {
      throw new IllegalStateException("broken connection");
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
      JsonMapper.builder()
          .registerSubtypes(
              TestSeed.class,
              TestSlotSpec.class,
              TestPayload.class,
              TestConnection.class,
              BrokenConnection.class)
          .build();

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
              () ->
                  new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT)
                      .validate(spec(seed)))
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
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper, LIMIT);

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
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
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
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper, LIMIT);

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
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper, LIMIT);
    assertThatThrownBy(() -> validator.validate(new TestSlotSpec(null, "x".repeat(2048))))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("spec envelope exceeds max bytes");
  }

  @Test
  void agentWireCapacity_acceptsLargeSeed_andRejectsOverLimitBeforeSlotCreation() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    SpecModule module = mock(SpecModule.class);

    TestSeed normal = new TestSeed(List.of("x".repeat(100 * 1024)));
    TestSlotSpec normalSpec = spec(normal);
    when(module.toSeedPayload(normalSpec)).thenReturn(new TestPayload(normal.entries));
    assertThatCode(() -> validator.validate(normalSpec)).doesNotThrowAnyException();
    assertThatCode(() -> validator.validateAgentWire(normalSpec, module, false))
        .doesNotThrowAnyException();

    TestSeed huge = new TestSeed(List.of("x".repeat(9 * 1024 * 1024)));
    TestSlotSpec hugeSpec = spec(huge);
    when(module.toSeedPayload(hugeSpec)).thenReturn(new TestPayload(huge.entries));
    assertThatThrownBy(() -> validator.validateAgentWire(hugeSpec, module, false))
        .isInstanceOf(UnprocessableEntityException.class)
        .satisfies(
            exception -> {
              Object[] args = ((UnprocessableEntityException) exception).getArgs();
              assertThat(((Number) args[1]).longValue()).isEqualTo(8_388_608L);

              assertThat(args[2]).isEqualTo("ACQUIRE");
            });
  }

  @Test
  void oversizedSeedShortCircuitsBeforeShellComputation() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    SpecModule module = mock(SpecModule.class);
    TestSeed huge = new TestSeed(List.of("x".repeat(9 * 1024 * 1024)));
    TestSlotSpec hugeSpec = spec(huge);
    when(module.toSeedPayload(hugeSpec)).thenReturn(new TestPayload(huge.entries));
    long seedBytes = mapper.writeValueAsBytes(huge).length;

    assertThatCode(() -> validator.validate(hugeSpec)).doesNotThrowAnyException();

    assertThatThrownBy(() -> validator.validateAgentWire(hugeSpec, module, false))
        .isInstanceOf(UnprocessableEntityException.class)
        .satisfies(
            exception -> {
              Object[] args = ((UnprocessableEntityException) exception).getArgs();
              assertThat(((Number) args[0]).longValue()).isEqualTo(seedBytes);
              assertThat(args[2]).isEqualTo("ACQUIRE");
            });
  }

  @Test
  void nullSeedStillValidatesWireShell() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    TestSlotSpec spec = new TestSlotSpec(null, "caller");

    assertThatCode(() -> validator.validateAgentWire(spec, mock(SpecModule.class), false))
        .doesNotThrowAnyException();
    assertThatCode(() -> validator.validateAgentWire(spec, mock(SpecModule.class), true))
        .doesNotThrowAnyException();
  }

  @Test
  void oversizedSeedShortCircuitsAtConfiguredSmallChannelLimit() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, 1024);
    TestSeed seed = new TestSeed(List.of("x".repeat(2000)));
    TestSlotSpec spec = spec(seed);
    assertThat(mapper.writeValueAsBytes(seed).length).isGreaterThan(1024);

    assertThatThrownBy(() -> validator.validateAgentWire(spec, mock(SpecModule.class), false))
        .isInstanceOf(UnprocessableEntityException.class)
        .hasStackTraceContaining("SeedLimitValidator.validateAgentWire")
        .satisfies(
            exception -> {
              Object[] args = ((UnprocessableEntityException) exception).getArgs();
              assertThat(((Number) args[0]).longValue()).isGreaterThan(1024);
              assertThat(((Number) args[1]).longValue()).isEqualTo(1024);
              assertThat(args[2]).isEqualTo("ACQUIRE");
            });
  }

  @Test
  void bareAcquireIsNotChargedForSnapshotOnlySeedCopy() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    SpecModule module = mock(SpecModule.class);
    TestSeed fiveMiB = new TestSeed(List.of("x".repeat(5 * 1024 * 1024)));
    TestSlotSpec spec = spec(fiveMiB);
    when(module.toSeedPayload(spec)).thenReturn(new TestPayload(fiveMiB.entries));

    assertThatCode(() -> validator.validateAgentWire(spec, module, false))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> validator.validateAgentWire(spec, module, true))
        .isInstanceOf(UnprocessableEntityException.class);
  }

  @Test
  void provisionAgentWireCapacity_usesSlotTruth_andRejectsOversizedSeed() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    SpecModule module = mock(SpecModule.class);
    TestSlotSpec persisted = spec(new TestSeed(List.of()));
    SlotEntity slot = new SlotEntity();
    slot.setCategory("seed-limit-test");
    slot.setResourceName("resource");
    slot.setSpec(persisted);

    TestSeed normal = new TestSeed(List.of("x".repeat(100 * 1024)));
    when(module.toSeedPayload(persisted, normal)).thenReturn(new TestPayload(normal.entries));
    assertThatCode(() -> validator.validateProvision(normal)).doesNotThrowAnyException();
    assertThatCode(() -> validator.validateProvisionAgentWire(normal, slot, module))
        .doesNotThrowAnyException();

    TestSeed huge = new TestSeed(List.of("x".repeat(9 * 1024 * 1024)));
    when(module.toSeedPayload(persisted, huge)).thenReturn(new TestPayload(huge.entries));
    assertThatThrownBy(() -> validator.validateProvisionAgentWire(huge, slot, module))
        .isInstanceOf(UnprocessableEntityException.class)
        .satisfies(
            exception -> {
              Object[] args = ((UnprocessableEntityException) exception).getArgs();
              assertThat(((Number) args[1]).longValue()).isEqualTo(8_388_608L);

              assertThat(args[2]).isEqualTo("PROVISION");
            });
  }

  @Test
  void provisionWireValidationSkipsNullSeedAndNullPayload() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    SpecModule module = mock(SpecModule.class);
    SlotEntity slot = new SlotEntity();
    slot.setCategory("seed-limit-test");
    slot.setSpec(spec(new TestSeed(List.of())));

    assertThatCode(() -> validator.validateProvisionAgentWire(null, slot, module))
        .doesNotThrowAnyException();
    TestSeed seed = new TestSeed(List.of("x"));
    when(module.toSeedPayload(slot.getSpec(), seed)).thenReturn(null);
    assertThatCode(() -> validator.validateProvisionAgentWire(seed, slot, module))
        .doesNotThrowAnyException();
  }

  @Test
  void provisionWireValidationUsesTenantCredentialsAndConnection() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    SpecModule module = mock(SpecModule.class);
    TestSlotSpec persisted = spec(new TestSeed(List.of()));
    SlotEntity slot = new SlotEntity();
    slot.setCategory("seed-limit-test");
    slot.setResourceName("resource");
    slot.setTenantId("tenant-1");
    slot.setSpec(persisted);
    slot.setCredentials(new SlotCredentials("slot-user", "slot-pass", null));
    slot.setConnection(new TestConnection());
    TestSeed seed = new TestSeed(List.of("x"));
    when(module.toSeedPayload(persisted, seed)).thenReturn(new TestPayload(seed.entries));

    assertThatCode(() -> validator.validateProvisionAgentWire(seed, slot, module))
        .doesNotThrowAnyException();

    slot.setCredentials(new SlotCredentials(null, null, "slot-token"));
    slot.setConnection(null);
    assertThatCode(() -> validator.validateProvisionAgentWire(seed, slot, module))
        .doesNotThrowAnyException();
  }

  @Test
  void provisionWireValidationFailsFastOnBrokenConnectionSerialization() {
    SeedLimitValidator validator = new SeedLimitValidator(new SeedLimitProperties(), mapper, LIMIT);
    SpecModule module = mock(SpecModule.class);
    TestSlotSpec persisted = spec(new TestSeed(List.of()));
    SlotEntity slot = new SlotEntity();
    slot.setCategory("seed-limit-test");
    slot.setResourceName("resource");
    slot.setSpec(persisted);
    slot.setConnection(new BrokenConnection());
    TestSeed seed = new TestSeed(List.of("x"));
    when(module.toSeedPayload(persisted, seed)).thenReturn(new TestPayload(seed.entries));

    assertThatThrownBy(() -> validator.validateProvisionAgentWire(seed, slot, module))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("agent wire connection serialization failed");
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
    SeedLimitValidator validator = new SeedLimitValidator(properties, mapper, LIMIT);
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
    SeedLimitValidator globalValidator = new SeedLimitValidator(global, mapper, LIMIT);
    assertThat(globalValidator.effectiveEntryLimit(stricter)).isEqualTo(1);
    assertThatThrownBy(() -> globalValidator.validate(spec(stricter)))
        .isInstanceOf(BadRequestException.class);
  }
}
