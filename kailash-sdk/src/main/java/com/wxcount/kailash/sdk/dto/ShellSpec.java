/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * Phase-one shell parameters (2026-10-11 privileged-execution consolidation design §2.2) — the
 * shell spec the engine translates from the consumer {@link SlotSpec} and hands to the driver's
 * {@code acquire}/{@code deprovision}/{@code snapshot}/{@code restoreSameNamespace(ShellRequest)}.
 *
 * <p><b>Content cannot be carried in this type</b>: the field set is fixed (pinned via reflection
 * in {@code ContractClosureTest}) and consists entirely of shell toggles kailash derives itself —
 * suffix is a whitelist-validated identifier and toggles are explicit {@code Boolean} fields only.
 * The content fields a consumer could pass (SQL/JSON/document collections/topology —
 * seedSql/indexConfig/entries) live in {@code SeedPayload} (phase two) and are mutually exclusive
 * with this type at the type level.
 *
 * <p>No {@code Map<ToggleKey, Boolean>}: enum addressing is wordier than fields and adds two
 * concepts for just two toggles — not worth it; no "plugin-defined toggle subclass": subclass field
 * types would be uncontrolled and would reopen the content injection surface. Adding a toggle for a
 * new plugin = adding one {@code Boolean} field to this core record — security-sensitive admin DDL
 * behavior toggles deserve core review by design, not to be slipped in casually by plugins.
 *
 * @param suffix resource name suffix (the kailash-derived suffix of schema/database/index/bucket;
 *     null = non-suffixed resources such as redis/vhost). Enters this field only after whitelist
 *     validation by the translation layer
 * @param precreateResource whether to pre-create the resource shell (true = an empty resource is
 *     created right at acquire; null is treated as false)
 * @param requestedCredentials credential group designation (the consumer requests to join a shared
 *     group; null = not specified, the driver derives per-slot credentials). Input of the
 *     name-collision check (engine check 1 + driver check 2)
 * @param version resource version constraint (null = unrestricted; the engine validates it against
 *     the driver's {@code supportedVersions()} list and uses it as a placement filter)
 * @param createSchemaPrivilege plugin boolean toggle (pg/mysql): whether to grant the consumer the
 *     privilege to create schemas/databases within this resource; null is treated as false
 * @param proxyPort plugin numeric parameter (chrome): the socks5 proxy port of the consumer context
 *     (null means no proxy is configured; direct connectivity depends on the Chrome host network;
 *     ownership validation P0 ③ is listed separately in docs/18 and skipped this iteration). The
 *     first numeric shell parameter — still a port value with kailash-derived semantics, not free
 *     content
 * @author kailash-sdk
 * @since 0.3.0
 */
public record ShellSpec(
    String suffix,
    Boolean precreateResource,
    SlotCredentials requestedCredentials,
    String version,
    Boolean createSchemaPrivilege,
    Integer proxyPort) {}
