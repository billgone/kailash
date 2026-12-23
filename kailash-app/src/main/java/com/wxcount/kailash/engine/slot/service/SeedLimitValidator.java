/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.UnprocessableEntityException;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.kailash.engine.config.SeedLimitProperties;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedEntryCountUnsupportedException;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
public class SeedLimitValidator {

  private static final int MAX_RESOURCE_NAME_CHARS = 255;

  private static final int MAX_SLOT_USERNAME_CHARS = 255;

  private static final int MAX_TENANT_ID_CHARS = 64;

  private static final int MAX_INSTANCE_NAME_CHARS = 64;

  private static final int MAX_SNAPSHOT_REF_CHARS = 128;

  private static final String MAX_OPERATION_ID = "op-" + "x".repeat(21);

  private static final String MAX_SLOT_ID = "slot-" + "x".repeat(21);

  private final SeedLimitProperties properties;
  private final ObjectMapper objectMapper;

  private final int maxAgentMessageBytes;

  public SeedLimitValidator(
      SeedLimitProperties properties, ObjectMapper objectMapper, int maxAgentMessageBytes) {
    this.properties = properties;
    this.objectMapper = objectMapper;
    this.maxAgentMessageBytes = maxAgentMessageBytes;
  }

  public long maxBytes() {
    return Math.min(properties.getMaxBytes(), SeedLimitProperties.HARD_MAX_BYTES);
  }

  public int maxEntries() {
    return Math.min(properties.getMaxEntries(), SeedLimitProperties.HARD_MAX_ENTRIES);
  }

  public long maxSpecEnvelopeBytes() {
    return Math.min(
        properties.getMaxSpecEnvelopeBytes(), SeedLimitProperties.HARD_MAX_SPEC_ENVELOPE_BYTES);
  }

  public int effectiveEntryLimit(SeedSpec seed) {
    return Math.min(maxEntries(), seed.seedEntryLimit());
  }

  public void validate(SlotSpec spec) {
    SeedSpec seed = spec.seed();
    byte[] seedJson = seed == null ? null : serialize(seed, "seed");
    byte[] specJson = serialize(spec, "spec");
    validate(
        seed,
        seedJson,
        specJson.length - (seedJson == null ? 0 : seedJson.length),
        spec.category());
  }

  public void validateAgentWire(SlotSpec spec, SpecModule module, boolean withSnapshot) {

    SeedSpec seed = spec.seed();
    if (seed == null) {
      validateAgentWireShell(spec, module, withSnapshot);
      return;
    }
    long seedBytes = serialize(seed, "seed").length;
    if (seedBytes > maxAgentMessageBytes) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[seed-limit] agent channel short-circuit, seedBytes={}, limit={}",
            seedBytes,
            maxAgentMessageBytes);
      }
      throw oversizedAgentMessage(seedBytes, maxAgentMessageBytes, "ACQUIRE");
    }
    validateAgentWireShell(spec, module, withSnapshot);
  }

  private void validateAgentWireShell(SlotSpec spec, SpecModule module, boolean withSnapshot) {
    ObjectNode shell = shellPayload(spec);
    long deprovisionBytes = requestBytes("slot.deprovision", shell);
    long maxBytes = deprovisionBytes;
    if (withSnapshot) {
      ObjectNode acquire = shell.deepCopy();
      acquire.put("snapshotRef", maxUtf8(MAX_SNAPSHOT_REF_CHARS));
      SeedPayload seedPayload = module.toSeedPayload(spec);
      if (seedPayload != null) {
        acquire.set("seed", objectMapper.valueToTree(seedPayload));
      }
      maxBytes = Math.max(maxBytes, requestBytes("slot.acquire", acquire));
    }
    validateAgentWireBytes(maxBytes, "ACQUIRE");
  }

  public void validateProvision(SeedSpec seed) {
    if (seed == null) {
      return;
    }
    byte[] seedJson = serialize(seed, "seed");
    byte[] requestJson = serialize(new ProvisionRequest(seed), "provision request");
    validate(seed, seedJson, requestJson.length - seedJson.length, seed.category());
  }

  public void validateProvisionAgentWire(SeedSpec seed, SlotEntity slot, SpecModule module) {
    if (seed == null) {
      return;
    }
    SeedPayload payload = module.toSeedPayload(slot.getSpec(), seed);
    if (payload == null) {
      return;
    }
    ObjectNode node = objectMapper.createObjectNode();
    node.put("category", slot.getCategory());
    node.put("resourceName", slot.getResourceName());
    putTenantId(node, slot.getTenantId());
    putSlotCredentials(node, slot.getCredentials());
    putConnection(node, slot.getConnection());
    node.set("seed", objectMapper.valueToTree(payload));
    validateAgentWireBytes(requestBytes("slot.provision", node), "PROVISION");
  }

  private ObjectNode shellPayload(SlotSpec spec) {
    ObjectNode payload = objectMapper.createObjectNode();
    payload.put("category", spec.category());
    payload.set("spec", objectMapper.valueToTree(spec));
    payload.put("resourceName", maxUtf8(MAX_RESOURCE_NAME_CHARS));
    payload.put("slotUsername", maxUtf8(MAX_SLOT_USERNAME_CHARS));
    payload.put("tenantId", maxUtf8(MAX_TENANT_ID_CHARS));
    return payload;
  }

  private long requestBytes(String method, ObjectNode payload) {
    ObjectNode params = objectMapper.createObjectNode();
    params.put("operationId", MAX_OPERATION_ID);
    params.put("slotId", MAX_SLOT_ID);
    params.put("instanceName", maxUtf8(MAX_INSTANCE_NAME_CHARS));
    params.put("payload", payload.toString());
    String request =
        objectMapper.writeValueAsString(JsonRpcRequest.call(method, params, Long.MAX_VALUE));
    return JsonRpcMessageLimits.utf8Length(request);
  }

  private static String maxUtf8(int chars) {
    return "😀".repeat(chars);
  }

  private void validateAgentWireBytes(long actual, String operationType) {
    if (actual > maxAgentMessageBytes) {
      throw oversizedAgentMessage(actual, maxAgentMessageBytes, operationType);
    }
  }

  private static UnprocessableEntityException oversizedAgentMessage(
      long actual, long limit, String operationType) {
    return new UnprocessableEntityException(
        AgentErrorCode.AGENT_MESSAGE_TOO_LARGE, new Object[] {actual, limit, operationType});
  }

  private static void putTenantId(ObjectNode node, String tenantId) {
    if (tenantId == null) {
      node.putNull("tenantId");
    } else {
      node.put("tenantId", tenantId);
    }
  }

  private static void putSlotCredentials(ObjectNode node, SlotCredentials credentials) {
    if (credentials == null) {
      return;
    }
    if (credentials.username() != null) {
      node.put("slotUsername", credentials.username());
    }
    if (credentials.password() != null) {
      node.put("slotPassword", credentials.password());
    } else if (credentials.token() != null) {
      node.put("slotToken", credentials.token());
    }
  }

  private void putConnection(ObjectNode node, ResourceConnection connection) {
    if (connection == null) {
      return;
    }
    try {
      String json = objectMapper.writerFor(ResourceConnection.class).writeValueAsString(connection);
      node.set("connection", objectMapper.readTree(json));
    } catch (JacksonException e) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "agent wire connection serialization failed");
    }
  }

  private void validate(SeedSpec seed, byte[] seedJson, long envelopeBytes, String category) {
    if (seed != null) {
      validateEntryCount(seed);
      long byteLimit = maxBytes();
      if (seedJson.length > byteLimit) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "seed exceeds max bytes: category="
                + seed.category()
                + ", actual="
                + seedJson.length
                + ", limit="
                + byteLimit);
      }
    }
    if (envelopeBytes < 0) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "spec envelope byte count is negative for category=" + category);
    }
    long envelopeLimit = maxSpecEnvelopeBytes();
    if (envelopeBytes > envelopeLimit) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "spec envelope exceeds max bytes: category="
              + category
              + ", actual="
              + envelopeBytes
              + ", limit="
              + envelopeLimit);
    }
  }

  private void validateEntryCount(SeedSpec seed) {
    final int actualEntries;
    try {
      actualEntries = seed.seedEntryCount();
    } catch (SeedEntryCountUnsupportedException e) {
      String message =
          "Plugin seed spec must implement seedEntryCount() during migration: "
              + seed.getClass().getName()
              + " (category="
              + seed.category()
              + ")";
      log.error("[seed-limit] {}", message, e);
      throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, message);
    }
    int entryLimit = effectiveEntryLimit(seed);
    if (actualEntries > entryLimit) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "seed exceeds max entries: category="
              + seed.category()
              + ", actual="
              + actualEntries
              + ", limit="
              + entryLimit);
    }
  }

  private byte[] serialize(Object value, String description) {
    try {
      return objectMapper.writeValueAsBytes(value);
    } catch (JacksonException e) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "seed " + description + " serialization failed");
    }
  }
}
