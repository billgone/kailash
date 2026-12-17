/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SlotEntityTest {

  @Test
  void gettersReturnConstructedValues() {
    Instant now = Instant.parse("2026-08-08T00:00:00Z");
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("s1");
    slot.setCategory("elasticsearch");
    slot.setResourceName("tenant_demo_knowledge");
    slot.setEndpoint("http://localhost:19200");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setOwner("u1");
    slot.setCreatedAt(now);

    assertThat(slot.getSlotId()).isEqualTo("s1");
    assertThat(slot.getCategory()).isEqualTo("elasticsearch");
    assertThat(slot.getResourceName()).isEqualTo("tenant_demo_knowledge");
    assertThat(slot.getEndpoint()).isEqualTo("http://localhost:19200");
    assertThat(slot.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(slot.getOwner()).isEqualTo("u1");
    assertThat(slot.getCreatedAt()).isEqualTo(now);
  }

  @Test
  void specGetterReturnsAssignedInstance() {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("tenant_demo_knowledge", null);
    SlotEntity slot = new SlotEntity();
    slot.setSpec(spec);

    assertThat(slot.getSpec()).isSameAs(spec);
  }

  @Test
  void credentialsRoundTripsThroughThreeColumns() {
    SlotEntity slot = new SlotEntity();

    slot.setCredentials(new SlotCredentials("demo", "secret", null));
    assertThat(slot.getCredentials()).isEqualTo(new SlotCredentials("demo", "secret", null));

    slot.setCredentials(new SlotCredentials(null, null, "jwt-token"));
    assertThat(slot.getCredentials()).isEqualTo(new SlotCredentials(null, null, "jwt-token"));

    slot.setCredentials(null);
    assertThat(slot.getCredentials()).isNull();
  }

  @Test
  void settersUpdateFields() {
    SlotEntity slot = new SlotEntity();
    slot.setStatus(SlotStatus.ALLOCATED);
    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);

    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx", null);
    slot.setSpec(spec);
    assertThat(slot.getSpec()).isSameAs(spec);

    EngineTestSlotSpec other = new EngineTestSlotSpec("other", null);
    slot.setSpec(other);
    assertThat(slot.getSpec()).isSameAs(other);
  }

  @Test
  @SuppressWarnings("deprecation")
  void idAndDeprecatedColumnAccessorsRoundTrip() {
    SlotEntity slot = new SlotEntity();
    slot.setId(42L);
    assertThat(slot.getId()).isEqualTo(42L);

    slot.setManagementUrl("http://hatchet-mgmt:18888");
    assertThat(slot.getManagementUrl()).isEqualTo("http://hatchet-mgmt:18888");
  }

  @Test
  void idempotencyKeyRoundTrips() {
    SlotEntity slot = new SlotEntity();
    assertThat(slot.getIdempotencyKey()).as("keyless acquire leaves the column null").isNull();

    slot.setIdempotencyKey("idem-20261128-1");
    assertThat(slot.getIdempotencyKey()).isEqualTo("idem-20261128-1");

    slot.setIdempotencyKey(null);
    assertThat(slot.getIdempotencyKey()).isNull();
  }
}
