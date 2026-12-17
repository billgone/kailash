/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/**
 * chrome plugin DTO registration (no seed — seedSpecType() uses the interface default null, same as
 * hatchet).
 */
public class ChromeSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return ChromeSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return ChromeConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((ChromeConnection) connection).deriveUrls(credentials);
  }

  /**
   * Shell-parameter translation: base-class fields pass through from the SPI default, plus chrome's
   * {@code proxyPort} (the context's socks5 proxy port — the numeric shell parameter of {@link
   * ShellSpec}; null means no proxy is configured, and direct connectivity depends on the Chrome
   * host network).
   *
   * <p>Fixed on 2026-10-18: the translation-layer rework of the 2026-10-11 privileged-execution
   * consolidation left this field out of the SPI default (always null) — per-context tunnel proxy
   * broke entirely as a result (the driver could never assemble proxyServer, so chrome was always
   * direct). First exposed by the tunnel-chain cases of the external-browser e2e on their first run
   * (the local full run does not consume proxyPort, so it stayed hidden).
   */
  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    ShellSpec base = SpecModule.super.toShellSpec(spec);
    return new ShellSpec(
        base.suffix(),
        base.precreateResource(),
        base.requestedCredentials(),
        base.version(),
        base.createSchemaPrivilege(),
        ((ChromeSlotSpec) spec).proxyPort());
  }

  /**
   * chrome has no seed surface — the single-argument form (the engine acquire combined path) always
   * returns null.
   */
  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return null;
  }

  /**
   * chrome has no seed surface — the standalone provision channel rejects a non-empty seed
   * explicitly (preserving the old driver-side rejection contract: the engine's translation step
   * fails fast, the rejection point moved up from the driver to the translation, and the behavior
   * is verbatim-equivalent).
   *
   * @throws UnsupportedOperationException seed is non-null and non-empty (chrome slots do not
   *     support seed)
   */
  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    if (requestSeed == null || requestSeed.isEmpty()) {
      return null;
    }
    throw unsupported(
        "chrome slots do not support seed (ChromeSlotSpec carries no seed field; a browser context"
            + " takes no initialization data)");
  }

  /**
   * The construction point for the UOE contract form (exception rule adaptation): the SPI contract
   * type for "designed-not-supported" is {@link UnsupportedOperationException} — the engine
   * facade's translation point catches it by type and turns it into 501; it must not be swapped for
   * a BaseException subclass. A separate factory method gives the "contract-form UOE" product one
   * unified comment, while the throw side stays a plain method call.
   */
  private static UnsupportedOperationException unsupported(String message) {
    return new UnsupportedOperationException(message);
  }

  @Override
  public String description() {
    return "A Chrome browser context (CDP). Use when you need an isolated browser context for frontend "
        + "e2e or crawling - one slot = a CDP browser context on a shared chrome instance, accessed "
        + "through the kailash CDP relay.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "chrome", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme=http(s), host/port = the CDP relay, path = /api/slots/{slotId}/cdp), urls = ws (the WebSocket CDP endpoint - use this one) and http (debugging/HTTP discovery only); credentials = null (CDP has no credential semantics - the relay authorizes with your kailash account: Authorization header, or ?token= query as fallback).
        Usage: point a CDP client (e.g. agent-browser/playwright/puppeteer) at the ws url - mainstream clients' HTTP auto-discovery does not fit the relay path, so the ws key is the supported entry.
        Notes: proxyPort optional - when set, this context reaches the network through the tunnel socks5 proxy; precreateResource/version/requestedCredentials not applicable (any non-null value -> 400; the context is created on acquire); no seed.""";
  }
}
