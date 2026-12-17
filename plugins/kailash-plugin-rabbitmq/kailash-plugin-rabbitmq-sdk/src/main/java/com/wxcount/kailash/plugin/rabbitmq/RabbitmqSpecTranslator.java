/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.sdk.dto.ShellSpec;

/**
 * Translator from the consumer {@link RabbitmqSlotSpec} to the engine↔driver contract parameters
 * (2026-10-11 privileged-execution consolidation design §2.2/§3.6).
 *
 * <p>Shell parameters (vhostName/credential group/version) go into {@link ShellSpec} — vhostName
 * passes the {@link RabbitmqIdentifierValidator} suffix whitelist (null = purely random vhost name,
 * null passed through); content (the exchanges/queues/bindings topology) goes into {@link
 * RabbitmqSeedPayload} — phase two declares it over AMQP as the slot user, never through the
 * management plane.
 */
public final class RabbitmqSpecTranslator {
  private RabbitmqSpecTranslator() {}

  /**
   * Shell-parameter translation: vhostName is validated and lands in {@code suffix} (null/empty
   * passed through as null — purely random derivation semantics); base-class shell fields pass
   * through (the two privilege switches are not RabbitMQ semantics and stay null).
   *
   * @throws com.wxcount.common.exception.BadRequestException vhostName is illegal
   */
  public static ShellSpec toShellSpec(RabbitmqSlotSpec spec) {
    String suffix =
        spec.vhostName() == null || spec.vhostName().isEmpty()
            ? null
            : RabbitmqIdentifierValidator.validateSuffix(spec.vhostName(), "vhostName");
    return new ShellSpec(
        suffix, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  /**
   * Content translation: the three non-empty topology lists go into {@link RabbitmqSeedPayload}; an
   * empty topology returns {@code null}.
   */
  public static RabbitmqSeedPayload toSeedPayload(RabbitmqSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  /**
   * Direct content translation (used by the standalone provision channel — the topology is the
   * request seed as-is); an empty topology returns {@code null}.
   */
  public static RabbitmqSeedPayload toSeedPayload(RabbitmqSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RabbitmqSeedPayload(seed.exchanges(), seed.queues(), seed.bindings());
  }
}
