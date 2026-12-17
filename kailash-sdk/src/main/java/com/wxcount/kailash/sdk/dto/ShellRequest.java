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
 *     It is only an identity string — the password never enters this request, so the symmetry rule
 *     stays intact)
 * @param spec shell parameters (translated by the engine from the consumer spec, see {@link
 *     ShellSpec})
 * @param instance the instance handle bound by placement (with admin credentials and attributes;
 *     null for instanceless categories — drivers such as demo manage their own storage and never
 *     touch instances)
 * @param consumerSpec the consumer's polymorphic spec (the deserialized {@code ka_slot.spec} row
 *     value; nullable). Drivers never read it — it is the wire source for the remote dispatch
 *     channel (agent-only C2 Task 3): the remote dispatcher serializes it as the operation
 *     payload's {@code spec} key (with the {@code category} type id), and the agent side derives
 *     the shell parameters and the inline seed content from it via its own {@code SpecModule}
 *     translation — the translated {@link ShellSpec} is not polymorphic and cannot carry the type
 *     id, while the inline seed translation needs the full consumer spec. The embedded channel
 *     ignores it (the kernel consumes the already-translated {@code spec}).
 * @param tenantId the slot's tenant identifier ({@code ka_slot.tenant_id}; {@code null} for ROOT /
 *     platform-scoped slots). Used by drivers for tenant-scoped credential group isolation (H6) and
 *     per-tenant allowlists such as chrome proxyPort (M1).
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
    String tenantId) {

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
    this(slotId, resourceName, slotUsername, spec, instance, consumerSpec, null);
  }

  /**
   * Compatibility constructor without the consumer spec or tenantId (the pre-0.6.0 shape) — for
   * direct construction call sites (driver L2 ITs / UTs) that never cross the remote wire.
   * Production assembly always uses the canonical constructor.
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
    this(slotId, resourceName, slotUsername, spec, instance, null, null);
  }
}
