/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.CategoryDetail;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import java.util.List;

/**
 * categories discovery and enablement toggle contract
 * (kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md §4.7/§4.8).
 *
 * <p><b>Three-party implementation contract</b> (same as {@link SlotApi}):
 *
 * <ul>
 *   <li><b>Server Facade</b>: Category Facade implements {@code CategoriesApi} (in-process
 *       orchestration)
 *   <li><b>Server Controller</b>: Category Controller implements {@code CategoriesApi} (REST entry
 *       point)
 *   <li><b>Generated Client</b>: OpenAPI generated (Java/Python/TS), calls the remote REST endpoint
 * </ul>
 *
 * <p><b>Design constraints</b>: no Spring types, no entity dependencies — exposes DTOs only;
 * exceptions are propagated via {@code com.wxcount.common.exception.BaseException} subclasses.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface CategoriesApi {

  /**
   * Lists all categories actually mounted and discovered by this instance (first-party +
   * third-party plugins; enabled does not affect visibility,
   * kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md §4.8).
   *
   * @return list of runtime category descriptions
   */
  List<CategoryInfo> listCategories();

  /**
   * category detail: the runtime state of {@link CategoryInfo} + introspection of the spec/seed
   * fields (name/JSON type/required/description) + the plugin self-description ({@code
   * SpecModule.description()}/{@code usage()}) — the single answer to the three meta-questions
   * "which resources exist / what features each has / how to call it" (shared by the REST detail
   * endpoint and the MCP {@code describe_category} tool).
   *
   * @param category discriminator name ({@code @JsonTypeName})
   * @return the detail
   * @throws com.wxcount.common.exception.NotFoundException unknown category (CATEGORY_NOT_FOUND)
   */
  CategoryDetail getCategoryDetail(String category);

  /**
   * enable: flips the enablement override flag to true (idempotent; persisted, survives restarts).
   * The driver is always wired and its instances are registered at startup — after enable, acquire
   * on this category is immediately usable (no resource bring-up step).
   *
   * @param category discriminator name ({@code @JsonTypeName})
   * @throws com.wxcount.common.exception.NotFoundException unknown category (CATEGORY_NOT_FOUND)
   */
  void enable(String category);

  /**
   * disable: flips the enablement override flag to false (idempotent; persisted, survives
   * restarts). Rejected when the category has active slots (409 SLOT_STATE_CONFLICT); after
   * disable, new acquire requests are rejected (400 CATEGORY_DISABLED), while the underlying
   * instances and existing slots are unaffected and become usable again immediately after
   * re-enable.
   *
   * @param category discriminator name ({@code @JsonTypeName})
   * @throws com.wxcount.common.exception.NotFoundException unknown category (CATEGORY_NOT_FOUND)
   * @throws com.wxcount.common.exception.ConflictException the category has active slots
   *     (SLOT_STATE_CONFLICT)
   */
  void disable(String category);
}
