/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * phase two (consumer input execution) request — <b>slot credential context + m6 trusted on-behalf
 * installation handle</b>: the driver uses it to connect to the infrastructure and execute consumer
 * content ({@code SeedPayload}), and when cluster-global objects are declared (e.g. an es index
 * template) it uses the handle to locate the instance for a trusted on-behalf installation.
 *
 * <p>Naming symmetry rule (2026-10-11 privileged-execution consolidation design §2.2; revised in m6
 * 2026-10-16): {@code SeedRequest} = the slot-credential execution identity, {@code ShellRequest} =
 * the admin shell-operation identity — the parameter type of each of the six lifecycle methods
 * tells the primary identity at a glance. This request is the parameter of {@code provision} and
 * {@code restoreSameNamespace(SeedRequest, ref)} (the restored-slot step) — however malicious the
 * consumer content may be, the worst it can do is wreak havoc within its own slot's permission
 * domain.
 *
 * <p><b>m6 exception (2026-10-16)</b>: {@code instance} is the full instance handle backfilled by
 * the engine (with admin credentials, assembled from the same source as {@code
 * ShellRequest.instance()}) — cluster-global objects such as index templates have no per-name ACL,
 * so slot credentials cannot install them (as of m6 2026-10-16 the slot user no longer holds the
 * {@code manage_index_templates} cluster privilege either); the driver installs them on behalf via
 * the admin channel inside provision, with mandatory validation before installation (template name
 * whitelist + every {@code index_patterns} entry locked to this group's prefix). The handle reaches
 * only the driver (kailash's own trusted code); the consumer-facing surface (REST DTO) is
 * unchanged; the actual content execution (seedDocs/indexConfig) still runs under slot credentials.
 * The field set is pinned by reflection in {@code ContractClosureTest}.
 *
 * @param slotId unique slot identifier
 * @param resourceName resource name derived by kailash (schema/database/index/bucket/vhost; the
 *     final name written back by the driver at acquire)
 * @param slotCredentials the slot's own credentials (written back at acquire, read by the engine
 *     from the slot row; the connection identity = the consumer permission domain itself)
 * @param connection the slot's structured connection (the {@link ResourceConnection} subclass the
 *     driver wrote back at acquire, persisted in the slot row and re-read for provision/restore —
 *     the former endpoint string's replacement; the driver reads its category-specific fields from
 *     the concrete subclass instead of parsing a URL)
 * @param instance full handle of the bound instance (backfilled by the engine, with admin
 *     credentials — for the driver's trusted on-behalf installation to locate the instance only;
 *     null for instanceless categories)
 * @param tenantId the slot's tenant identifier ({@code ka_slot.tenant_id}; {@code null} for ROOT /
 *     platform-scoped slots). Carried across seed-side wire operations (PROVISION / RESTORE seed
 *     step) so agent-side execution preserves tenant context consistently.
 * @param poolResourceId stable pool resource identity; {@code null} for ordinary non-pooled seed
 * @param poolGeneration pool resource generation addressed by the seed
 * @param poolAttempt pool resource attempt addressed by the seed
 * @param requestId caller request correlation identifier; nullable
 * @param operationId operation journal identifier; nullable
 * @param agentId executing agent identifier; nullable
 * @author kailash-sdk
 * @since 0.3.0
 */
public record SeedRequest(
    String slotId,
    String resourceName,
    SlotCredentials slotCredentials,
    ResourceConnection connection,
    InstanceHandle instance,
    String tenantId,
    String poolResourceId,
    Long poolGeneration,
    Long poolAttempt,
    String requestId,
    String operationId,
    String agentId) {

  /** Compatibility constructor without log context. */
  public SeedRequest(
      String slotId,
      String resourceName,
      SlotCredentials slotCredentials,
      ResourceConnection connection,
      InstanceHandle instance,
      String tenantId,
      String poolResourceId,
      Long poolGeneration,
      Long poolAttempt) {
    this(
        slotId,
        resourceName,
        slotCredentials,
        connection,
        instance,
        tenantId,
        poolResourceId,
        poolGeneration,
        poolAttempt,
        null,
        null,
        null);
  }

  /** Compatibility constructor without pool identity (ordinary non-pooled seed). */
  public SeedRequest(
      String slotId,
      String resourceName,
      SlotCredentials slotCredentials,
      ResourceConnection connection,
      InstanceHandle instance,
      String tenantId) {
    this(slotId, resourceName, slotCredentials, connection, instance, tenantId, null, null, null);
  }

  /**
   * Compatibility constructor without tenantId (defaults to {@code null} — platform scope), for
   * direct test call sites. Production assembly always uses the canonical constructor.
   *
   * @param slotId unique slot identifier
   * @param resourceName resource name
   * @param slotCredentials slot credentials
   * @param connection structured connection
   * @param instance bound instance handle
   */
  public SeedRequest(
      String slotId,
      String resourceName,
      SlotCredentials slotCredentials,
      ResourceConnection connection,
      InstanceHandle instance) {
    this(slotId, resourceName, slotCredentials, connection, instance, null, null, null, null);
  }
}
