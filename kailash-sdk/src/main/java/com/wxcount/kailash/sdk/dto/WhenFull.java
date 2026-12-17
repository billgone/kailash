/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Acceptance policy when acquire hits capacity
 * (kailash/docs/superpowers/specs/2026-09-04-kailash-capacity-stateless-design.md §3.3). FAIL_FAST
 * returns 503 immediately; WAIT retries by polling outside the transaction until wait-timeout.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public enum WhenFull {
  @JsonProperty("FAIL_FAST")
  FAIL_FAST,

  @JsonProperty("WAIT")
  WAIT
}
