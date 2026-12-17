/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Declarative installation request for an ES index template (declared by the consumer in {@link
 * EsSlotSpec#templates()} and installed by kailash on the slot's behalf - the 2026-10 m6 security
 * fix replacing the removed {@code templatePrivilege} cluster grant).
 *
 * <p><b>Why declare instead of grant</b>: an index template is an ES cluster-global object, and the
 * {@code manage_index_templates} privilege cannot be scoped by template name (an ES capability
 * limit) - granting that privilege to the slot user would let the holder modify/delete templates
 * hitting other groups' future indexes. The consumption scenario is declarative (the templates
 * needed are known before the slot is created), so the installation action moves into kailash's
 * trusted path: the consumer only declares "what is needed", and the driver installs it with an
 * admin connection on the slot's behalf.
 *
 * <p><b>Group prefix placeholder</b> ({@link #GROUP_PREFIX_PLACEHOLDER}): the group hex (the
 * 8-character random segment inside the prefix {@code kg-<8hex>-}) is derived on the spot by {@code
 * SlotNameDeriver} at acquire time and is unknowable to the consumer beforehand - without the
 * placeholder, a single acquire could not declare a template that hits this group at all
 * (hardcoding another group's hex would be the counterexample). So the body may carry a {@code
 * {GROUP_PREFIX}} placeholder: the driver replaces it with this slot's real group prefix before
 * installing (constant-time string replacement, the whole body at once, no regex); only the
 * replaced body enters the "every index_patterns entry must start with the group prefix" validation
 * and is also the body actually sent to ES. The placeholder only lets the consumer "write it down"
 * before acquire; it relaxes no security boundary (the replaced body still passes the same
 * validation and is still installed through the trusted on-behalf path). A body without the
 * placeholder keeps the old behavior: index_patterns must start with {@code kg-<group-hex>-}
 * literally.
 *
 * <p>JSON shape: record component names are the property names (Jackson 3 binds records by
 * component, no {@code @JsonProperty} needed) - {@code {"name":"kb","body":"{...}"}}.
 *
 * @param name template name <b>suffix</b> (not the full template name): passes the translation
 *     layer's {@link EsIndexSuffixValidator} whitelist fail-fast (it goes into the driver's URL
 *     path); the driver prepends the group prefix when installing, so the final template name =
 *     {@code kg-<group-hex>-<name>} - template names are naturally locked inside this group's
 *     namespace and cannot clash with other groups
 * @param body template JSON string (passed through as the request body of ES {@code PUT
 *     _index_template/<final template name>}, containing {@code index_patterns}). <b>Security
 *     constraint</b>: every entry of {@code index_patterns} must start with this group's prefix
 *     {@code kg-<group-hex>-}, validated by the driver before installing (the translation layer
 *     cannot see the group hex - the prefix is derived only at driver acquire time); violations are
 *     rejected at install, preventing declarations that hit other groups' indexes. The group prefix
 *     position may carry the {@link #GROUP_PREFIX_PLACEHOLDER} placeholder (a writing convenience
 *     when the real hex is unknown before acquire; the driver replaces it with the real prefix
 *     before installing)
 * @author kailash-sdk
 * @since 1.0
 */
@Schema(
    description =
        "Declarative index template installed by kailash with admin credentials on behalf of the"
            + " slot. name is a suffix (final name = kg-<group-hex>-<name>); body is the index"
            + " template JSON - every entry of its index_patterns must start with the slot group"
            + " prefix kg-<group-hex>- (validated before install). The group hex is derived"
            + " randomly at acquire time, so body may contain the literal placeholder"
            + " {GROUP_PREFIX} anywhere - the driver replaces it with the real group prefix"
            + " before validation and installs the replaced body (a body without the placeholder"
            + " must start its index_patterns literally with kg-<group-hex>-).")
public record EsTemplateDeclaration(String name, String body) {

  /**
   * Group prefix placeholder ({@code {GROUP_PREFIX}}): its presence in a body means "put this
   * slot's real group prefix {@code kg-<group-hex>-} here".
   *
   * <p>Why it exists: the group hex is derived randomly at acquire time, so before acquiring, the
   * consumer cannot write an {@code index_patterns} starting with the real hex - without the
   * placeholder, a single acquire could not declare a template hitting this group. In the trusted
   * on-behalf install path the driver uses {@code String.replace} (constant-time, whole body) to
   * replace it with the real prefix, and the replaced body still passes the "starts with the group
   * prefix" validation - no security boundary is relaxed; the declaration simply becomes writable
   * before acquire.
   */
  public static final String GROUP_PREFIX_PLACEHOLDER = "{GROUP_PREFIX}";
}
