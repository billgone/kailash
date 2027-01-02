/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotErrorCodeTest {

  @Test
  void slotNotFound_codeAndHttpStatus() {
    assertEquals("SLOT-1001", SlotErrorCode.SLOT_NOT_FOUND.code());
    assertEquals(404, SlotErrorCode.SLOT_NOT_FOUND.httpStatus());
    assertEquals("kailash.slot.not_found", SlotErrorCode.SLOT_NOT_FOUND.messageKey());
  }

  @Test
  void slotStateConflict_codeAndHttpStatus() {
    assertEquals("SLOT-1002", SlotErrorCode.SLOT_STATE_CONFLICT.code());
    assertEquals(409, SlotErrorCode.SLOT_STATE_CONFLICT.httpStatus());
  }

  @Test
  void unknownCategory_codeAndHttpStatus() {
    assertEquals("SLOT-1003", SlotErrorCode.UNKNOWN_CATEGORY.code());
    assertEquals(400, SlotErrorCode.UNKNOWN_CATEGORY.httpStatus());
  }

  @Test
  void provisionFailed_codeAndHttpStatus() {
    assertEquals("SLOT-1004", SlotErrorCode.PROVISION_FAILED.code());
    assertEquals(500, SlotErrorCode.PROVISION_FAILED.httpStatus());
  }

  @Test
  void snapshotNotFound_codeAndHttpStatus() {
    assertEquals("SLOT-1018", SlotErrorCode.SNAPSHOT_NOT_FOUND.code());
    assertEquals(404, SlotErrorCode.SNAPSHOT_NOT_FOUND.httpStatus());
    assertEquals("kailash.slot.snapshot_not_found", SlotErrorCode.SNAPSHOT_NOT_FOUND.messageKey());
  }

  @Test
  void snapshotAgentUnavailable_codeAndHttpStatus() {

    assertEquals("SLOT-1021", SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE.code());
    assertEquals(409, SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE.httpStatus());
    assertEquals(
        "kailash.slot.snapshot_agent_unavailable",
        SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE.messageKey());
  }

  @Test
  void snapshotQuotaExceeded_codeAndHttpStatus() {
    assertEquals("SLOT-1019", SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED.code());
    assertEquals(400, SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED.httpStatus());
    assertEquals(
        "kailash.slot.snapshot_quota_exceeded", SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED.messageKey());
  }

  @Test
  void allCodesRegisteredViaStaticBlock() {

    SlotErrorCode.values();
    assertTrue(ErrorCodeRegistry.isRegistered(SlotErrorCode.SLOT_NOT_FOUND.code()));
    assertTrue(ErrorCodeRegistry.isRegistered(SlotErrorCode.PROVISION_FAILED.code()));
  }

  @Test
  void placementConflictPreservesRawMessage() {
    assertThat(SlotErrorCode.SLOT_PLACEMENT_CONFLICT.preserveRawMessage()).isTrue();
  }

  @Test
  void probeLogsUnsupported_codeAndHttpStatus() {
    assertEquals("SLOT-1023", SlotErrorCode.PROBE_LOGS_UNSUPPORTED.code());
    assertEquals(501, SlotErrorCode.PROBE_LOGS_UNSUPPORTED.httpStatus());
    assertEquals(
        "kailash.slot.probe_logs_unsupported", SlotErrorCode.PROBE_LOGS_UNSUPPORTED.messageKey());
  }

  @Test
  void specFieldInvalid_contract() {
    assertEquals("SLOT-1025", SlotErrorCode.SPEC_FIELD_INVALID.code());
    assertEquals(400, SlotErrorCode.SPEC_FIELD_INVALID.httpStatus());
    assertEquals("kailash.slot.spec_field_invalid", SlotErrorCode.SPEC_FIELD_INVALID.messageKey());
    assertThat(SlotErrorCode.SPEC_FIELD_INVALID.preserveRawMessage()).isTrue();
  }

  @Test
  void instanceAgentMismatch_contract() {

    assertEquals("SLOT-1026", SlotErrorCode.INSTANCE_AGENT_MISMATCH.code());
    assertEquals(409, SlotErrorCode.INSTANCE_AGENT_MISMATCH.httpStatus());
    assertEquals(
        "kailash.slot.instance_agent_mismatch", SlotErrorCode.INSTANCE_AGENT_MISMATCH.messageKey());
    assertThat(SlotErrorCode.INSTANCE_AGENT_MISMATCH.preserveRawMessage()).isTrue();
  }

  @Test
  void poolResourceNotFound_contract() {
    assertEquals("SLOT-1027", SlotErrorCode.POOL_RESOURCE_NOT_FOUND.code());
    assertEquals(404, SlotErrorCode.POOL_RESOURCE_NOT_FOUND.httpStatus());
    assertEquals(
        "kailash.slot.pool_resource_not_found", SlotErrorCode.POOL_RESOURCE_NOT_FOUND.messageKey());
    assertThat(SlotErrorCode.POOL_RESOURCE_NOT_FOUND.preserveRawMessage()).isTrue();
  }

  @Test
  void poolActionUnsupported_contract() {
    assertEquals("SLOT-1028", SlotErrorCode.POOL_ACTION_UNSUPPORTED.code());
    assertEquals(501, SlotErrorCode.POOL_ACTION_UNSUPPORTED.httpStatus());
    assertEquals(
        "kailash.slot.pool_action_unsupported", SlotErrorCode.POOL_ACTION_UNSUPPORTED.messageKey());
    assertThat(SlotErrorCode.POOL_ACTION_UNSUPPORTED.preserveRawMessage()).isFalse();
  }

  @Test
  void preserveRawMessage_exactNineCodes() {

    Set<String> preserving =
        Arrays.stream(SlotErrorCode.values())
            .filter(ErrorCode -> ErrorCode.preserveRawMessage())
            .map(ErrorCode -> ErrorCode.code())
            .collect(Collectors.toSet());
    assertThat(preserving)
        .containsExactlyInAnyOrder(
            "SLOT-1001",
            "SLOT-1016",
            "SLOT-1017",
            "SLOT-1018",
            "SLOT-1019",
            "SLOT-1022",
            "SLOT-1025",
            "SLOT-1026",
            "SLOT-1027");
  }

  @Test
  void notFoundFamily_preservesRawMessage() {
    assertThat(SlotErrorCode.SLOT_NOT_FOUND.preserveRawMessage()).isTrue();
    assertThat(SlotErrorCode.SNAPSHOT_NOT_FOUND.preserveRawMessage()).isTrue();
    assertThat(SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED.preserveRawMessage()).isTrue();
  }
}
