/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * chrome slot spec (category="chrome") — one slot = one CDP browser context on a registered chrome
 * instance.
 *
 * <p>Extension field: {@link #proxyPort()} (optional) — the SOCKS5 proxy port for the chrome
 * context; when non-null, the driver combines the configured {@code
 * kailash.plugin.chrome.tunnel-host} (default kailash-tunnel) with the port into {@code
 * socks5://<host>:<port>} and passes it to {@code Target.createBrowserContext} (per-context proxy;
 * a broken tunnel = fail-closed navigation errors). Omitted or null means no proxy is configured;
 * whether direct connection works depends on the network attached to the Chrome host (remote tunnel
 * design D3, 2026-09-09-kailash-chrome-remote-tunnel-design.md).
 *
 * <p>Seed semantics: chrome has no seed ({@link SlotSpec#seed()} default-null semantics apply, same
 * as hatchet — this class does not override it).
 *
 * <p>A class instead of a record: a record cannot extend the abstract base class {@link SlotSpec}.
 * The only extension field is {@link #proxyPort()}, and it is nullable (it carries default
 * semantics) → no explicit constructor is written (the implicit default constructor serves as the
 * Jackson deserialization entry point).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("chrome")
public class ChromeSlotSpec extends SlotSpec {

  /**
   * Optional SOCKS5 proxy port for the chrome context (null means no proxy is configured; direct
   * connectivity depends on the Chrome host's network). The value is the reverse SOCKS port this
   * developer machine registered on the tunnel server (one person, one machine, one port; single
   * source = `KAILASH_SOCKS_PORT` in `.env.local`). The host part is not carried by the consumer —
   * it is a deployment fact (a docker network service name), owned by the driver config {@code
   * kailash.plugin.chrome.tunnel-host}.
   */
  @Schema(
      description =
          "Optional SOCKS5 proxy port for this browser context (per-context egress via the "
              + "kailash tunnel); null means no proxy is configured, and direct connectivity "
              + "depends on the Chrome host network.")
  @Min(1)
  @Max(65_535)
  private Integer proxyPort;

  @JsonProperty("proxyPort")
  public Integer proxyPort() {
    return proxyPort;
  }

  @JsonProperty("proxyPort")
  public void setProxyPort(Integer proxyPort) {
    this.proxyPort = proxyPort;
  }

  @Override
  public String category() {
    return "chrome";
  }

  /**
   * Placeholder resource name ({@code ctx-<slotId>}): the real contextId is assigned by chrome at
   * acquire time (the return value of createBrowserContext), and the driver overwrites this
   * placeholder via {@code AcquireResult.resourceName}.
   */
  @Override
  public String resourceName(String slotId) {
    return "ctx-" + slotId;
  }
}
