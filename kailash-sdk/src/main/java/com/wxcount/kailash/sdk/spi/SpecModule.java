/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.kailash.sdk.dto.GaugeFieldDoc;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import java.util.Map;

/**
 * Plugin DTO registration: registers the plugin's spec/seed classes with the engine (pure category
 * → class metadata, zero container dependency).
 *
 * <p>Implementations are not discovered through the Spring container; they register via the JDK
 * {@link java.util.ServiceLoader} — the implementation jar lists all implementation class names in
 * the {@code META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule} file, and the engine scans
 * the classpath with ServiceLoader at startup to collect them (first-party and third-party jars
 * share the same mechanism, no bean wiring). Each collected registration drives two things: (1)
 * registering the spec classes into the ObjectMapper (Jackson automatically builds the
 * "discriminator name → class" map from each class's {@code @JsonTypeName}); (2) reconciling with
 * {@code SlotDriver} — a driver without a registration, or a categoryId that does not match
 * {@code @JsonTypeName}, fails startup on detection; the reverse (a registration without a driver)
 * only warns and lets it through: the category of an incomplete deployment stays visible (it
 * appears in the category list) but unusable (acquire errors), without failing startup.
 *
 * <p>The discriminator name is not declared by this interface — the single source is the
 * {@code @JsonTypeName} on the DTO class: whichever side serializes reads the class annotation, so
 * consumers write the right category without doing any registration.
 */
public interface SpecModule {

  /** The slot provisioning spec type (required). */
  Class<? extends SlotSpec> slotSpecType();

  /**
   * The slot connection type (required): the concrete {@link ResourceConnection} subclass this
   * category's driver writes back at acquire (annotated {@code @JsonTypeName}) — registered into
   * the ObjectMapper the same way as {@link #slotSpecType()}, from three consumers of the same
   * single source: the engine ({@code KailashSpecRegistrar}, so {@code AcquireResult} / {@code
   * SeedRequest} round-trip to the concrete subclass), the agent ({@code AgentBeanConfiguration},
   * so an agent-executed {@code AcquireResult} restores from JSON), and the slot-row connection
   * JSON converter.
   *
   * @return the category's {@code ResourceConnection} subclass (never {@code null} — every category
   *     with a driver has a connection shape; {@code demo} carries all-null base fields but still
   *     has a class)
   */
  Class<? extends ResourceConnection> connectionType();

  /**
   * Computes the category's connection URL set ({@code urls} on {@code Slot}/{@code SlotView}) from
   * the persisted connection + this call's credentials — <b>computed at the exit, never
   * persisted</b>: the slot row stores only the connection JSON; acquire responses and the {@code
   * GET /api/slots} list call this on the fly wherever slots are returned to clients.
   *
   * <p>Keys and formats are category-owned (slot-connection redesign design 2026-11-24 §3.3; {@code
   * Auth}-suffixed keys = the credential-carrying variants of the same-named plain keys).
   * Assembly/encoding/masking goes through the shared {@code
   * com.wxcount.kailash.sdk.dto.ConnectionUrls} utility — plugins provide keys and formats only,
   * never their own encoder, so userinfo/query encoding and {@code toString()} redaction stay
   * single-sourced.
   *
   * @param connection the slot's persisted connection (the concrete subclass registered by {@link
   *     #connectionType()})
   * @param credentials the slot's credentials ({@code null} = unauthenticated category — omit the
   *     {@code Auth} keys entirely)
   * @return ordered key → URL map (never {@code null}; a category without any URL — demo — returns
   *     an empty map; iteration order is the client-facing key order)
   */
  Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials);

  /**
   * The slot seed spec type (nullable — categories without a seed such as hatchet return {@code
   * null}).
   */
  default Class<? extends SeedSpec> seedSpecType() {
    return null;
  }

  /**
   * gauge key documentation (the keys this category's driver fills into {@code
   * InstanceHealth#gauges} during instance probing — e.g. PG's connections/connections_limit).
   * Surfaced via {@code GET /api/categories/{category}} detail's {@code gaugeFields} component.
   * Categories without watermark collection inherit the default (empty list).
   */
  default List<GaugeFieldDoc> gaugeFields() {
    return List.of();
  }

  /**
   * The phase-two payload carrier type (nullable — same nullability as {@link #seedSpecType()};
   * categories whose {@link #toSeedPayload} never yields a carrier, such as hatchet/chrome, leave
   * the default).
   *
   * <p>Registration source for the payload subtype on both mappers (agent-only C2 Task 3 wire
   * contract): the control plane serializes a translated {@link SeedPayload} (dispatcher's {@code
   * seed} key) and the agent side deserializes it back — both sides need the "category
   * discriminator → concrete class" mapping built from this report entry plus the
   * {@code @JsonTypeName} on the payload class.
   */
  default Class<? extends SeedPayload> payloadType() {
    return null;
  }

  /**
   * The category's slotted-resource domain size (agent-only C2 Task 6a, engine de-driver): {@code
   * 0} = a non-slotted category (resourceName is derived randomly via {@code
   * spec.resourceName(slotId)}); a positive value = the resource positions of this category are the
   * integers of {@code [0, n)} — the engine placement side picks the smallest free position via
   * {@code SlotDrivers.pickResourceSlot(existingResourceNames, n)} and overwrites {@code
   * resourceName}.
   *
   * <p>Reported here (not read off a driver) because the engine image no longer carries drivers —
   * the slot domain size is a category-level contract fact that lives with the spec registration
   * (redis: 16 databases per instance, a protocol-fixed number). Only redis overrides this today.
   */
  default int resourceSlotCount() {
    return 0;
  }

  /**
   * Whether instance endpoints for this category must be bare HTTP(S) URLs, without a path, query,
   * or fragment.
   *
   * <p>The canonical shape accepted by the validator is {@code http(s)://host:port}: a lowercase
   * {@code http} or {@code https} scheme, an explicit port in 1..65535, no user info, and a path
   * that is empty or a single trailing slash (query and fragment components must be absent
   * entirely, including an empty {@code ?} or {@code #}).
   *
   * <p>This category-level contract fact is reported here because the engine image carries no
   * drivers and cannot read the requirement from a driver. When {@code true}, the engine
   * registration chain calls {@link EndpointShapeValidator#requireBareHttpUrl}. The rule follows a
   * construction- time client constraint: minio-java rejects a non-root path with {@code
   * IllegalArgumentException("no path allowed in endpoint")}, which must surface before
   * registration succeeds.
   *
   * <p>The default {@code false} means the category has no such constraint; only MinIO overrides it
   * to {@code true} today.
   */
  default boolean requiresBareHttpEndpoint() {
    return false;
  }

  /**
   * Whether this category uses the persisted group hex for resource namespaces. The default is
   * {@code false}; only categories that need a group namespace override it.
   */
  default boolean usesGroupHex() {
    return false;
  }

  /**
   * Consumer spec → the phase-one shell parameters {@link ShellSpec} (the engine-side translation
   * entry of the 2026-10-11 privileged execution containment design §2.2; each plugin's
   * registration overrides it and delegates to its own translator).
   *
   * <p>The suffix whitelist validation must happen inside this method (fail fast at the translation
   * step) — an invalid identifier never reaches the driver, let alone the instance. The default
   * implementation fills only the base shell fields
   * (precreateResource/requestedCredentials/version), for categories without a suffix
   * (redis/hatchet/chrome/demo) to inherit directly.
   *
   * @param spec the slot spec submitted by the consumer (the REST DTO as-is)
   * @return the shell parameters (content cannot fit in — the field set is pinned reflectively by
   *     ContractClosureTest)
   * @throws com.wxcount.common.exception.BadRequestException an invalid identifier (400, passed
   *     through by engine unchanged)
   */
  default ShellSpec toShellSpec(SlotSpec spec) {
    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  /**
   * Consumer spec → the phase-two payload carrier {@link SeedPayload} (each plugin's registration
   * overrides it and delegates to its own translator; the subclasses live in each plugin's sdk).
   *
   * <p>Categories without a seed (hatchet/chrome/demo) inherit the default and return {@code null};
   * categories with a seed return {@code null} for an empty seed as well (whether phase two is a
   * no-op is decided by engine; the SPI contract stays unchanged).
   *
   * @param spec the slot spec submitted by the consumer
   * @return the payload carrier ({@code null} = nothing to execute)
   */
  default SeedPayload toSeedPayload(SlotSpec spec) {
    return null;
  }

  /**
   * Content translation for the standalone provision channel: the data comes from the request
   * body's seed (what this run will load), and the structural base comes from the slot row's
   * persisted spec (e.g. es's indexConfig).
   *
   * <p>The only difference from {@link #toSeedPayload(SlotSpec)} is the content source — on the
   * acquire all-in-one path the content = the full request spec; on this channel the data = the
   * request body and the structure = the row's persisted values. The default returns {@code null}
   * (categories with no seed surface — see each plugin's override for hatchet/chrome: chrome throws
   * {@link UnsupportedOperationException} for a non-empty seed, keeping the "chrome accepts no
   * seed" contract).
   *
   * @param persistedSpec the slot row's persisted spec (the structural base; the deserialized
   *     ka_slot.spec column value)
   * @param requestSeed the seed from this provision request body ({@code null} = empty no-op)
   * @return the payload carrier ({@code null} = nothing to execute)
   */
  default SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    return null;
  }

  /**
   * One-sentence statement of what this resource is and when to use it (semantics copied from the
   * SKILL.md frontmatter description convention).
   *
   * <p>The single source for the description content of the MCP {@code describe_category} tool and
   * the {@code GET /api/categories/{category}} detail endpoint; a required abstract method (there
   * are no third-party plugins, so no do-nothing default is left behind).
   */
  String description();

  /**
   * Usage notes (semantics copied from the SKILL.md body convention): markdown — a ready-to-copy
   * acquire request JSON example, how to use the credentials once the slot is acquired, and
   * caveats.
   */
  String usage();
}
