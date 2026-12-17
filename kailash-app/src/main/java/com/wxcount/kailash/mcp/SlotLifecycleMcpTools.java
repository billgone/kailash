/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.framework.web.ValidationErrorCode;
import com.wxcount.kailash.app.web.UnknownFieldMessages;
import com.wxcount.kailash.sdk.api.SlotApi;
import com.wxcount.kailash.sdk.api.SnapshotApi;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;
import com.wxcount.kailash.sdk.dto.WhenFull;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.InvalidTypeIdException;
import tools.jackson.databind.exc.PropertyBindingException;
import tools.jackson.databind.node.ObjectNode;

@Component
public class SlotLifecycleMcpTools implements McpToolProvider {

  public static final String CALLER_APP = "kailash-mcp";

  private static final String ACQUIRE_SECURITY_NOTICE =
      "SECURITY: The result contains live credentials. Never repeat passwords, tokens, "
          + "or credential-bearing URLs in user-visible text, logs, reports, or messages to "
          + "other tools. Use them only to connect to this slot, and release the slot when done.";

  private final SlotApi slotApi;
  private final SnapshotApi snapshotApi;
  private final ObjectMapper mapper;
  private final Validator validator;

  public SlotLifecycleMcpTools(
      @Qualifier("slotFacade") SlotApi slotApi,
      @Qualifier("snapshotFacade") SnapshotApi snapshotApi,
      ObjectMapper mapper,
      Validator validator) {
    this.slotApi = slotApi;
    this.snapshotApi = snapshotApi;
    this.mapper = mapper;
    this.validator = validator;
  }

  @Override
  public List<SyncToolSpecification> tools() {
    return List.of(
        acquireSlot(),
        releaseSlot(),
        provisionSlot(),
        snapshotSlot(),
        restoreSnapshot(),
        deleteSnapshot());
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private SyncToolSpecification acquireSlot() {
    Map<String, Object> props = new HashMap<>();
    props.put(
        "category",
        McpToolSupport.str(
            "Resource type, e.g. postgresql / redis / demo (call list_categories for the full list)"));
    props.put(
        "timeoutSeconds",
        McpToolSupport.integer(
            "Slot time-to-live in seconds (required, 1-3600; size it to what the test actually"
                + " needs — the sweeper reclaims expired slots mid-use)"));
    props.put(
        "specJson",
        McpToolSupport.str(
            "JSON object with category-specific fields (optional). If unsure what to write, call "
                + "describe_category first and copy the example in its usage, e.g. pg's "
                + "{\"schemaSuffix\": \"mytest\"}. category/timeoutSeconds/callerApp/callerRun are filled in by the "
                + "server from tool arguments - do not put them here. idempotencyKey is likewise a"
                + " top-level tool argument, not a spec field - putting it here is rejected with"
                + " 400 (unknown field). Where the category supports"
                + " it, requestedCredentials {username, password} joins a credential group: same"
                + " username+password across acquires share one login, and the first acquire sets"
                + " the group password."));
    props.put(
        "snapshotId",
        McpToolSupport.str(
            "Snapshot ID to stamp this slot from (optional, template flow): the new slot is"
                + " created with the snapshot's contents and lands PROVISIONED. The snapshot must"
                + " be yours (or ROOT) and of the same category — take one with snapshot_slot"
                + " (autoDeleteOnRelease=false keeps it as a reusable template)."));
    props.put(
        "callerRun",
        McpToolSupport.str(
            "Identifier of this run (optional, defaults to today's date) - filter on it when cleaning up "
                + "slots you acquired"));
    props.put(
        "whenFull",
        McpToolSupport.str(
            "Behavior when capacity is full: FAIL_FAST (default, error immediately) or WAIT (queue until a slot frees up)"));
    props.put(
        "idempotencyKey",
        McpToolSupport.str(
            "Optional idempotency key: resending the SAME key with an UNCHANGED spec safely retries"
                + " a lost acquire response - the existing slot is returned instead of creating a"
                + " second one. One key per logical acquisition (use distinct keys when acquiring"
                + " several slots of the same category in one run); the key frees up once the slot"
                + " is released."));
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "acquire_slot", McpToolSupport.schema(props, List.of("category", "timeoutSeconds")))
            .description(
                "Acquire a test resource (one isolated slot). Returns connection (structured "
                    + "fields, shape depends on category) + urls (ready-made connection strings "
                    + "per client - pick the key matching your client; Auth-suffixed keys carry "
                    + "the credentials, plain keys do not) + credentials + resourceName, ready "
                    + "to use. Size timeoutSeconds to the actual need and always release_slot "
                    + "when done. Optional snapshotId stamps the new slot from a template "
                    + "snapshot (it lands PROVISIONED with the snapshot's contents). An optional "
                    + "idempotencyKey makes timed-out acquire retries safe. "
                    + ACQUIRE_SECURITY_NOTICE)
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      Map<String, Object> args = request.arguments();
                      SlotSpec spec = buildSpec(args);
                      McpToolSupport.validate(validator, spec);
                      WhenFull whenFull = parseWhenFull(args.get("whenFull"));
                      String snapshotId = (String) args.get("snapshotId");
                      String idempotencyKey = (String) args.get("idempotencyKey");
                      return McpToolSupport.ok(
                          mapper,
                          slotApi.acquire(
                              new AcquireRequest(
                                  spec, snapshotId, whenFull, null, idempotencyKey)));
                    }))
        .build();
  }

  private SlotSpec buildSpec(Map<String, Object> args) {
    ObjectNode specNode;
    Object specJson = args.get("specJson");
    try {
      specNode =
          specJson == null || specJson.toString().isBlank()
              ? mapper.createObjectNode()
              : (ObjectNode) mapper.readTree(specJson.toString());
    } catch (Exception e) {

      throw new BadRequestException(
          ValidationErrorCode.VALIDATION_FAILED,
          "specJson is not a valid JSON object: " + e.getMessage());
    }
    specNode.put("category", (String) args.get("category"));
    Object timeout = args.get("timeoutSeconds");
    if (timeout instanceof Number number) {
      specNode.put("timeoutSeconds", number.intValue());
    }

    specNode.put("callerApp", CALLER_APP);
    Object callerRun = args.get("callerRun");
    specNode.put(
        "callerRun", callerRun == null ? LocalDate.now().toString() : callerRun.toString());
    try {
      return mapper.treeToValue(specNode, SlotSpec.class);
    } catch (Exception e) {

      throw new BadRequestException(
          ValidationErrorCode.VALIDATION_FAILED,
          describeSpecFailure(e, (String) args.get("category"), "spec"));
    }
  }

  private static String describeSpecFailure(Exception e, String category, String subject) {
    if (e instanceof PropertyBindingException pbe && pbe.getPropertyName() != null) {
      return UnknownFieldMessages.unknownField(
          pbe.getPropertyName(),
          pbe.getKnownPropertyIds(),
          category != null ? category : UnknownFieldMessages.categoryOf(pbe));
    }
    if (e instanceof InvalidTypeIdException badType) {
      String typeId = badType.getTypeId();
      return typeId == null || typeId.isBlank()
          ? subject
              + " is missing the \"category\" discriminator field (call list_categories for the"
              + " valid categories)"
          : "unknown category \"" + typeId + "\" (call list_categories for the valid categories)";
    }
    return subject + " deserialization failed: " + e.getMessage();
  }

  private static WhenFull parseWhenFull(Object value) {
    if (value == null) {
      return WhenFull.FAIL_FAST;
    }
    try {
      return WhenFull.valueOf(value.toString());
    } catch (IllegalArgumentException e) {

      throw new BadRequestException(
          ValidationErrorCode.VALIDATION_FAILED, "whenFull must be one of: FAIL_FAST / WAIT");
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private SyncToolSpecification releaseSlot() {
    Map<String, Object> props = new HashMap<>();
    props.put("slotId", McpToolSupport.str("Slot ID"));
    McpSchema.Tool tool =
        McpSchema.Tool.builder("release_slot", McpToolSupport.schema(props, List.of("slotId")))
            .description(
                "Release a slot (you can only release your own; ROOT is unrestricted). "
                    + "The primary tool for cleaning up leftover slots. Release always drops the "
                    + "underlying resource; snapshot first with autoDeleteOnRelease=false if you "
                    + "need to keep the data.")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      Map<String, Object> args = request.arguments();
                      slotApi.release((String) args.get("slotId"));
                      return McpToolSupport.ok(mapper, Map.of("released", args.get("slotId")));
                    }))
        .build();
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private SyncToolSpecification provisionSlot() {
    Map<String, Object> props = new HashMap<>();
    props.put("slotId", McpToolSupport.str("Slot ID"));
    props.put(
        "seedJson",
        McpToolSupport.str(
            "Seed data JSON (must contain the category field; only category-specific seed fields"
                + " - unknown fields are rejected with 400), e.g. pg's "
                + "{\"category\": \"postgresql\", \"seedSql\": [\"CREATE TABLE t(id int)\"]}. For each category's "
                + "seed fields call describe_category and look at seedFields."));
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "provision_slot", McpToolSupport.schema(props, List.of("slotId", "seedJson")))
            .description(
                "Load seed data into a slot (create-table SQL / documents / objects etc., category-specific).")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      Map<String, Object> args = request.arguments();
                      SeedSpec seed;
                      try {
                        seed = mapper.readValue((String) args.get("seedJson"), SeedSpec.class);
                      } catch (Exception e) {

                        throw new BadRequestException(
                            ValidationErrorCode.VALIDATION_FAILED,
                            describeSpecFailure(e, null, "seed"));
                      }
                      ProvisionRequest body = new ProvisionRequest(seed);
                      McpToolSupport.validate(validator, body);
                      slotApi.provision((String) args.get("slotId"), body);
                      return McpToolSupport.ok(mapper, Map.of("provisioned", args.get("slotId")));
                    }))
        .build();
  }

  private SyncToolSpecification snapshotSlot() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "snapshot_slot",
                McpToolSupport.schema(
                    Map.of(
                        "slotId", McpToolSupport.str("Slot ID"),
                        "autoDeleteOnRelease",
                            McpToolSupport.bool(
                                "Whether the snapshot is deleted automatically when the slot is"
                                    + " released (default true — release-scoped baseline, also reaped by"
                                    + " the slot-TTL sweeper; pass false to keep it as a long-lived"
                                    + " template)")),
                    List.of("slotId")))
            .description(
                "Take a snapshot of a slot (returns a snapshotId; restore_snapshot rolls the SAME"
                    + " slot back to it later — it cannot stamp out new slots; use acquire_slot with"
                    + " snapshotId for that). Template pattern: seed once, snapshot with"
                    + " autoDeleteOnRelease=false, then stamp identical pre-seeded slots via"
                    + " acquire_slot with snapshotId.")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () ->
                        McpToolSupport.ok(
                            mapper,
                            slotApi.snapshot(
                                (String) request.arguments().get("slotId"),

                                new SnapshotCreateRequest(
                                    (Boolean) request.arguments().get("autoDeleteOnRelease"))))))
        .build();
  }

  private SyncToolSpecification restoreSnapshot() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "restore_snapshot",
                McpToolSupport.schema(
                    Map.of(
                        "snapshotId",
                        McpToolSupport.str(
                            "Snapshot ID (returned by snapshot_slot or list_snapshots)")),
                    List.of("snapshotId")))
            .description(
                "Restore the snapshot's SOURCE slot back to the snapshot's data (slot-level"
                    + " checkpoint/undo). This cannot target a different slot — to create a NEW"
                    + " slot from a snapshot template, use acquire_slot with snapshotId instead."
                    + " Data-level rollback, not a clean reset: it reloads each snapshotted"
                    + " table's rows and resets sequences, never executes CREATE/DROP TABLE"
                    + " DDL — tables/objects created after the snapshot are kept, and a"
                    + " snapshotted table whose columns were ALTERed afterwards fails the"
                    + " restore (column mismatch). (A foreign-key cycle batch with"
                    + " non-deferrable constraints temporarily drops and re-adds those"
                    + " constraints.) Release + re-acquire if you need a clean slate.")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      String snapshotId = (String) request.arguments().get("snapshotId");
                      snapshotApi.restore(snapshotId);
                      return McpToolSupport.ok(mapper, Map.of("restored", snapshotId));
                    }))
        .build();
  }

  private SyncToolSpecification deleteSnapshot() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "delete_snapshot",
                McpToolSupport.schema(
                    Map.of(
                        "snapshotId",
                        McpToolSupport.str(
                            "Snapshot ID (returned by snapshot_slot or list_snapshots)")),
                    List.of("snapshotId")))
            .description(
                "Delete a snapshot: its row and payload files (you can only delete your own;"
                    + " ROOT is unrestricted). For a template snapshot"
                    + " (autoDeleteOnRelease=false) this is the only reclaim path — snapshots"
                    + " have no TTL and are never evicted automatically.")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      String snapshotId = (String) request.arguments().get("snapshotId");
                      snapshotApi.deleteSnapshot(snapshotId);
                      return McpToolSupport.ok(mapper, Map.of("deleted", snapshotId));
                    }))
        .build();
  }
}
