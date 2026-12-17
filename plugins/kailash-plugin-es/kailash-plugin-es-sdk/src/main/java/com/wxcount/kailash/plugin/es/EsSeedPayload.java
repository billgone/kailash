/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Carrier for the consumer-declared content of an ES slot (produced by the engine translating
 * {@link EsSlotSpec}).
 *
 * <p>Two kinds of content with two execution identities, both applied in phase two (provision):
 * <b>indexConfig/seedDocs</b> run with the slot's own credentials - a bad structure at worst breaks
 * the slot's own indexes; <b>templates</b> are installed by the driver over an admin connection on
 * the slot's behalf (2026-10 m6: an index template is a cluster-global object, and the {@code
 * manage_index_templates} cluster privilege is no longer granted to the slot user). Before
 * installing, the driver validates that every entry of {@code index_patterns} starts with this
 * group's prefix {@code kg-<group-hex>-}; a declaration that would hit another group's indexes is
 * rejected, so the privilege boundary stays locked inside this group's namespace.
 *
 * @param indexConfig create-index structure (settings/mappings; null = no structure to create)
 * @param seedDocs bulk documents (empty = no data to load)
 * @param templates declarative template list (empty = no templates to install; null normalized to
 *     an empty list at construction)
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("elasticsearch")
public record EsSeedPayload(
    JsonNode indexConfig, List<Map<String, Object>> seedDocs, List<EsTemplateDeclaration> templates)
    implements SeedPayload {
  public EsSeedPayload {
    templates = templates == null ? List.of() : List.copyOf(templates);
  }
}
