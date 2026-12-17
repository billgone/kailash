/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/**
 * DTO registration for the demo plugin (pure metadata mapping category → spec classes, zero
 * container dependencies).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public class DemoSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return DemoSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return DemoConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((DemoConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return DemoSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return DemoSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return DemoSpecTranslator.toShellSpec((DemoSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return DemoSpecTranslator.toSeedPayload((DemoSlotSpec) spec);
  }

  @Override
  public String description() {
    return "An in-memory state-machine demo resource (zero containers). Purpose = a zero-container "
        + "regression target for the engine's generic lifecycle + a reference template for third-party "
        + "plugins - use it to exercise MCP/engine behavior, or copy its minimal correct SlotDriver "
        + "implementation when writing a new plugin.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "demo", "label": "tryout", "timeoutSeconds": 300, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: an in-memory state (no real infra) - connection carries all-null fields and urls is an empty object (nothing to connect to); label is stored verbatim in the spec (pass-through; the driver does not act on it).
        Usage: walk the full lifecycle (acquire -> provision to load entries -> snapshot/restore -> release) to verify engine behavior.
        Notes: zero external side effects; precreateResource fails with 400 when set (not supported - purely in-memory state, no resource entity); seed = the entries string list loaded on provision.""";
  }
}
