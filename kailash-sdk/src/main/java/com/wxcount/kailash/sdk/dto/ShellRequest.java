/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * Phase-one (shell preparation) request — <b>the sole entry point for admin credentials</b>:
 * carries the instance handle already resolved by the engine (including admin credentials), for the
 * driver's management steps of shell creation/teardown/snapshot/restore.
 *
 * <p>Naming symmetry rule (2026-10-11 privileged-execution consolidation design §2.2): {@code
 * ShellRequest} = admin credentials, {@code SeedRequest} = slot credentials — all six lifecycle
 * methods reveal their identity from the parameter type alone. Consumer content (seed/structure
 * definitions) cannot be carried in this request: {@link ShellSpec} has no content fields, so
 * within phase-one methods drivers can never obtain the "consumer content × admin credentials"
 * combination at <b>compile time</b>.
 *
 * @param slotId slot unique identifier
 * @param resourceName resource name — at the acquire phase it is the engine's placeholder name (the
 *     driver may write back the final name via {@code AcquireResult}); at the
 *     deprovision/snapshot/restore phases it is the final resource name of the slot row (the
 *     randomly derived group prefix cannot be recovered from shell parameters, so the engine
 *     carries it from the ka_slot row)
 * @param slotUsername the account name of the slot (the username in the {@code ka_slot.credentials}
 *     column — the group role/user/ACL account name the driver derives at acquire, whose random hex
 *     cannot be recovered from shell parameters; deprovision uses it to locate the account to drop.
 *     It is only an identity string. The separate {@code poolNextPassword} component carries the
 *     trusted engine-to-agent next-generation password and is redacted by {@link #toString()}.
 * @param spec shell parameters (translated by the engine from the consumer spec, see {@link
 *     ShellSpec})
 * @param instance the instance handle bound by placement (with admin credentials and attributes;
 *     null for instanceless categories — drivers such as demo manage their own storage and never
 *     touch instances)
 * @param consumerSpec the consumer's polymorphic spec (the deserialized {@code ka_slot.spec} row
 *     value; nullable). Drivers never read it — it is the wire source for the remote dispatch
 *     channel (agent-only C2 Task 3): the remote dispatcher serializes it as the operation
 *     payload's {@code spec} key (with the {@code category} type id), and the agent side derives
 *     only the shell parameters from it via its own {@code SpecModule} translation — the translated
 *     {@link ShellSpec} is not polymorphic and cannot carry the type id. The seed content is not
 *     derived on the agent side: a bare remote ACQUIRE only builds the shell and reports the real
 *     write-back; the engine translates the seed itself and sends it as a separate PROVISION after
 *     persisting that write-back (see {@link
 *     com.wxcount.kailash.sdk.driver.SlotDriver#performsInlineSeedProvision()}). The embedded
 *     channel ignores it (the kernel consumes the already-translated {@code spec}).
 * @param tenantId the slot's tenant identifier ({@code ka_slot.tenant_id}; {@code null} for ROOT /
 *     platform-scoped slots). Used by drivers for tenant-scoped credential group isolation (H6) and
 *     per-tenant allowlists such as chrome proxyPort (M1).
 * @param credentialGroupId the shared credential group row identifier; {@code null} selects a
 *     derived group, while a non-null value enables membership callbacks.
 * @param poolAction physical pool action for a pooled deprovision; {@code null} for acquire,
 *     provision, and ordinary non-pooled requests
 * @param poolResourceId stable pool resource identity shared by every generation and attempt;
 *     {@code null} selects the ordinary non-pooled path
 * @param poolGeneration generation of the pool resource addressed by this instruction
 * @param poolAttempt monotonically increasing attempt number within the pool resource
 * @param poolNextSchema next-generation schema name for prepare/recycle instructions
 * @param poolNextRole next-generation role name for prepare/recycle instructions
 * @param poolNextPassword next-generation password; serialized only on the trusted engine-to-agent
 *     channel and always redacted by {@link #toString()}
 * @param poolPrepareEndpoint management endpoint used by the interrupted attempt; non-null only
 *     when a worker must clean the old address before rebuilding on the current instance address
 * @param poolPreparePoolEndpoint consumer/PgBouncer endpoint used by the interrupted attempt; kept
 *     beside the management endpoint so cleanup never falls back to the newly registered address
 * @param requestId caller request correlation identifier; nullable
 * @param operationId operation journal identifier; nullable until the engine dispatches
 * @param agentId executing agent identifier; nullable
 * @param poolWorker whether this instruction originates from the engine's background pool worker;
 *     controls which PostgreSQL management connection pool serves pooled cleanup. Null or false
 *     selects the foreground/admin path; this is never inferred from request identifiers
 * @author kailash-sdk
 * @since 0.3.0
 */
public record ShellRequest(
    String slotId,
    String resourceName,
    String slotUsername,
    ShellSpec spec,
    InstanceHandle instance,
    SlotSpec consumerSpec,
    String tenantId,
    Long credentialGroupId,
    PoolAction poolAction,
    String poolResourceId,
    Long poolGeneration,
    Long poolAttempt,
    String poolNextSchema,
    String poolNextRole,
    String poolNextPassword,
    String poolPrepareEndpoint,
    String poolPreparePoolEndpoint,
    String requestId,
    String operationId,
    String agentId,
    Boolean poolWorker) {

  /**
   * Compatibility constructor for foreground instructions; pool worker origin defaults to false.
   */
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public ShellRequest(
      String slotId,
      String resourceName,
      String slotUsername,
      ShellSpec spec,
      InstanceHandle instance,
      SlotSpec consumerSpec,
      String tenantId,
      Long credentialGroupId,
      PoolAction poolAction,
      String poolResourceId,
      Long poolGeneration,
      Long poolAttempt,
      String poolNextSchema,
      String poolNextRole,
      String poolNextPassword,
      String poolPrepareEndpoint,
      String poolPreparePoolEndpoint,
      String requestId,
      String operationId,
      String agentId) {
    this(
        slotId,
        resourceName,
        slotUsername,
        spec,
        instance,
        consumerSpec,
        tenantId,
        credentialGroupId,
        poolAction,
        poolResourceId,
        poolGeneration,
        poolAttempt,
        poolNextSchema,
        poolNextRole,
        poolNextPassword,
        poolPrepareEndpoint,
        poolPreparePoolEndpoint,
        requestId,
        operationId,
        agentId,
        false);
  }

  /** Compatibility constructor without log context. */
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public ShellRequest(
      String slotId,
      String resourceName,
      String slotUsername,
      ShellSpec spec,
      InstanceHandle instance,
      SlotSpec consumerSpec,
      String tenantId,
      Long credentialGroupId,
      PoolAction poolAction,
      String poolResourceId,
      Long poolGeneration,
      Long poolAttempt,
      String poolNextSchema,
      String poolNextRole,
      String poolNextPassword,
      String poolPrepareEndpoint,
      String poolPreparePoolEndpoint) {
    this(
        slotId,
        resourceName,
        slotUsername,
        spec,
        instance,
        consumerSpec,
        tenantId,
        credentialGroupId,
        poolAction,
        poolResourceId,
        poolGeneration,
        poolAttempt,
        poolNextSchema,
        poolNextRole,
        poolNextPassword,
        poolPrepareEndpoint,
        poolPreparePoolEndpoint,
        null,
        null,
        null);
  }

  /** Compatibility constructor without cleanup endpoints (ordinary acquire/revoke requests). */
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public ShellRequest(
      String slotId,
      String resourceName,
      String slotUsername,
      ShellSpec spec,
      InstanceHandle instance,
      SlotSpec consumerSpec,
      String tenantId,
      Long credentialGroupId,
      PoolAction poolAction,
      String poolResourceId,
      Long poolGeneration,
      Long poolAttempt,
      String poolNextSchema,
      String poolNextRole,
      String poolNextPassword) {
    this(
        slotId,
        resourceName,
        slotUsername,
        spec,
        instance,
        consumerSpec,
        tenantId,
        credentialGroupId,
        poolAction,
        poolResourceId,
        poolGeneration,
        poolAttempt,
        poolNextSchema,
        poolNextRole,
        poolNextPassword,
        null,
        null);
  }

  /** Compatibility constructor without pool fields (ordinary non-pooled request). */
  public ShellRequest(
      String slotId,
      String resourceName,
      String slotUsername,
      ShellSpec spec,
      InstanceHandle instance,
      SlotSpec consumerSpec,
      String tenantId,
      Long credentialGroupId) {
    this(
        slotId,
        resourceName,
        slotUsername,
        spec,
        instance,
        consumerSpec,
        tenantId,
        credentialGroupId,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  /**
   * Compatibility constructor without credentialGroupId (defaults to {@code null} — derived group).
   *
   * @param slotId slot unique identifier
   * @param resourceName resource name
   * @param slotUsername slot account name
   * @param spec shell parameters
   * @param instance bound instance handle
   * @param consumerSpec consumer polymorphic spec
   * @param tenantId tenant identifier
   */
  public ShellRequest(
      String slotId,
      String resourceName,
      String slotUsername,
      ShellSpec spec,
      InstanceHandle instance,
      SlotSpec consumerSpec,
      String tenantId) {
    this(slotId, resourceName, slotUsername, spec, instance, consumerSpec, tenantId, null);
  }

  /**
   * Compatibility constructor without tenantId (defaults to {@code null} — platform scope).
   *
   * @param slotId slot unique identifier
   * @param resourceName resource name
   * @param slotUsername slot account name
   * @param spec shell parameters
   * @param instance bound instance handle
   * @param consumerSpec consumer polymorphic spec
   */
  public ShellRequest(
      String slotId,
      String resourceName,
      String slotUsername,
      ShellSpec spec,
      InstanceHandle instance,
      SlotSpec consumerSpec) {
    this(slotId, resourceName, slotUsername, spec, instance, consumerSpec, null, null);
  }

  /**
   * Compatibility constructor without the consumer spec, tenantId, or credentialGroupId (the
   * pre-0.6.0 shape) — for direct construction call sites (driver L2 ITs / UTs) that never cross
   * the remote wire. Production assembly always uses the canonical constructor.
   *
   * @param slotId slot unique identifier
   * @param resourceName resource name
   * @param slotUsername slot account name
   * @param spec shell parameters
   * @param instance bound instance handle
   */
  public ShellRequest(
      String slotId,
      String resourceName,
      String slotUsername,
      ShellSpec spec,
      InstanceHandle instance) {
    this(slotId, resourceName, slotUsername, spec, instance, null, null, null);
  }

  /**
   * Redacted log representation. Nested specs and instance attributes may contain consumer data or
   * credentials, so only their category identities are shown. The pool password is never printed.
   */
  @Override
  public String toString() {
    return "ShellRequest[slotId="
        + slotId
        + ", resourceName="
        + resourceName
        + ", slotUsername="
        + slotUsername
        + ", spec="
        + (spec == null ? null : spec.getClass().getSimpleName())
        + ", instance="
        + (instance == null ? null : instance.category() + "/" + instance.name())
        + ", consumerSpec="
        + (consumerSpec == null ? null : consumerSpec.category())
        + ", tenantId="
        + tenantId
        + ", credentialGroupId="
        + credentialGroupId
        + ", poolAction="
        + poolAction
        + ", poolResourceId="
        + poolResourceId
        + ", poolGeneration="
        + poolGeneration
        + ", poolAttempt="
        + poolAttempt
        + ", poolNextSchema="
        + poolNextSchema
        + ", poolNextRole="
        + poolNextRole
        + ", poolNextPassword="
        + (poolNextPassword == null ? null : "****")
        + ", poolPrepareEndpoint="
        + (poolPrepareEndpoint == null ? null : "****")
        + ", poolPreparePoolEndpoint="
        + (poolPreparePoolEndpoint == null ? null : "****")
        + ", requestId="
        + requestId
        + ", operationId="
        + operationId
        + ", agentId="
        + agentId
        + ", poolWorker="
        + poolWorker
        + "]";
  }
}
