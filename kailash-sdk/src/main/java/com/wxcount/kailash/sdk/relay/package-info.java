/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
/**
 * The CDP relay rewrite contract — frame/decision/context types and the {@link
 * com.wxcount.kailash.sdk.relay.CdpRelayHooks} rewrite policy SPI.
 *
 * <p>Design basis: kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2 "the
 * rewrite engine (two-layer model)" — a multitenant CDP proxy isolating tenants by browser context
 * on a shared chrome instance; the rewrite judgment (layer 1 generic parameter sanitization + layer
 * 2 explicit lists) is carried by hooks implementations provided by the category driver jars, and
 * the relay engine (the kailash-cdp-relay module) invokes them once per frame and executes the
 * disposition returned as {@link com.wxcount.kailash.sdk.relay.CommandDecision}/{@link
 * com.wxcount.kailash.sdk.relay.EventDecision} — the sdk only defines the contract; the relay has
 * zero chrome knowledge.
 */
package com.wxcount.kailash.sdk.relay;
