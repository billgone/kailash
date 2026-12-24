/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.indices.GetIndexResponse;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.es.EsIndexSuffixValidator;
import com.wxcount.kailash.plugin.es.EsTemplateDeclaration;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j
final class EsIndices {

  private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

  private final EsRuntime runtime;

  EsIndices(EsRuntime runtime) {
    this.runtime = runtime;
  }

  static String deriveIndexName(String groupHex, String suffix) {
    return suffix == null
        ? SlotNameDeriver.GROUP_PREFIX + groupHex + "-"
        : SlotNameDeriver.GROUP_PREFIX + groupHex + "-" + suffix;
  }

  void rejectIndexNameCollision(
      InstanceHandle instance, ElasticsearchClient client, String index, String suffix) {
    if (suffix != null && indexExistsByCandidate(instance, client, index)) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "elasticsearch index name collision: "
              + index
              + " already exists (suffix "
              + suffix
              + " collides within the same group - slots in the same group must use different suffixes)");
    }
  }

  boolean indexExistsByCandidate(
      InstanceHandle instance, ElasticsearchClient client, String candidateFullName) {
    try {
      return runtime.submitFor(
          instance,
          SlotErrorCode.PROVISION_FAILED,
          EsRuntime.AWAIT_LIGHT_SECONDS,
          () -> client.indices().exists(e -> e.index(candidateFullName)).value());
    } catch (Exception e) {
      log.error("[es-driver] indexExistsByCandidate failed, candidate={}", candidateFullName, e);
      throw new InternalErrorException(SlotErrorCode.PROVISION_FAILED, e);
    }
  }

  static void ensureIndex(
      String indexName, JsonNode indexConfig, ElasticsearchClient client, SeedRequest req)
      throws java.io.IOException {
    if (client.indices().exists(e -> e.index(indexName)).value()) {
      return;
    }
    String body =
        indexConfig == null ? "{\"mappings\":{},\"settings\":{}}" : indexConfig.toString();
    EsRuntime.RawResponse resp =
        EsRuntime.performRawRequest(
            EsRuntime.slotBaseUrl(req), req.slotCredentials(), "PUT", "/" + indexName, body);
    if (!resp.isOk()) {
      throw new InternalErrorException(
          SlotErrorCode.PROVISION_FAILED,
          "create index failed: HTTP "
              + resp.status()
              + ", index="
              + indexName
              + ", ES says: "
              + resp.body());
    }
    log.info("[es-driver] ensureIndex materialized: index={}", indexName);
  }

  static List<TemplateInstall> validateTemplateInstalls(
      String groupHex, List<EsTemplateDeclaration> templates) {
    String prefix = SlotNameDeriver.GROUP_PREFIX + groupHex + "-";
    List<TemplateInstall> installs = new ArrayList<>(templates.size());
    for (EsTemplateDeclaration template : templates) {
      EsIndexSuffixValidator.validate(template.name(), "templates[].name");

      boolean usedPlaceholder =
          template.body().contains(EsTemplateDeclaration.GROUP_PREFIX_PLACEHOLDER);
      String body = template.body().replace(EsTemplateDeclaration.GROUP_PREFIX_PLACEHOLDER, prefix);
      JsonNode parsed;
      try {
        parsed = JSON_MAPPER.readTree(body);
      } catch (JacksonException e) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "template body must be valid JSON: name=" + template.name());
      }
      JsonNode patterns = parsed.path("index_patterns");
      if (!patterns.isArray() || patterns.isEmpty()) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "template body requires non-empty index_patterns: name=" + template.name());
      }

      String replacedHint =
          usedPlaceholder
              ? " (shown after " + EsTemplateDeclaration.GROUP_PREFIX_PLACEHOLDER + " replacement)"
              : "";
      for (JsonNode pattern : patterns) {
        if (!pattern.asText().startsWith(prefix)) {
          throw new BadRequestException(
              SlotErrorCode.SPEC_FIELD_INVALID,
              "template index_patterns must stay within "
                  + prefix
                  + "* (got: "
                  + pattern.asText()
                  + replacedHint
                  + ")");
        }
      }
      installs.add(new TemplateInstall(prefix + template.name(), body));
    }
    return installs;
  }

  record TemplateInstall(String finalName, String body) {}

  static void deleteIndexIfExists(ElasticsearchClient client, String slotId, String index) {
    try {
      client.indices().delete(d -> d.index(index));
    } catch (ElasticsearchException e) {
      if (e.status() == 404) {
        log.warn(
            "[es-driver] delete index not found (idempotent skip), slotId={}, index={}",
            slotId,
            index);
      } else {
        throw e;
      }
    } catch (java.io.IOException e) {

      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "delete index failed: " + index, e);
    }
  }

  static void deleteGroupNamespaceIndices(
      ElasticsearchClient client, String slotId, String resourceName) {
    String groupHex = groupHexOf(resourceName);
    String pattern = SlotNameDeriver.GROUP_PREFIX + groupHex + "-*";
    GetIndexResponse existing;
    try {
      existing = client.indices().get(g -> g.index(pattern));
    } catch (ElasticsearchException e) {
      if (e.status() == 404) {

        log.info(
            "[es-driver] group namespace sweep: no index under {}, slotId={}", pattern, slotId);
        return;
      }
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "list group namespace failed: " + pattern, e);
    } catch (java.io.IOException e) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "list group namespace failed: " + pattern, e);
    }
    List<String> swept = existing.indices().keySet().stream().sorted().toList();
    for (String name : swept) {
      if (!name.startsWith(SlotNameDeriver.GROUP_PREFIX + groupHex + "-")) {

        log.warn(
            "[es-driver] group namespace sweep skipped out-of-namespace index: slotId={}, index={}",
            slotId,
            name);
        continue;
      }
      deleteIndexIfExists(client, slotId, name);
    }
    log.info(
        "[es-driver] group namespace swept: slotId={}, pattern={}, indices={}",
        slotId,
        pattern,
        swept);
  }

  static void deleteGroupNamespaceTemplates(
      ElasticsearchClient client, String slotId, String resourceName) {
    String groupHex = groupHexOf(resourceName);
    String prefix = SlotNameDeriver.GROUP_PREFIX + groupHex + "-";
    String pattern = prefix + "*";
    List<String> swept;
    try {
      swept =
          client.indices().getIndexTemplate(g -> g.name(pattern)).indexTemplates().stream()
              .map(
                  co.elastic.clients.elasticsearch.indices.get_index_template.IndexTemplateItem
                      ::name)
              .sorted()
              .toList();
    } catch (ElasticsearchException e) {
      if (e.status() == 404) {

        log.info(
            "[es-driver] group template sweep: no template under {}, slotId={}", pattern, slotId);
        return;
      }
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "list group templates failed: " + pattern, e);
    } catch (java.io.IOException e) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED, "list group templates failed: " + pattern, e);
    }
    for (String name : swept) {
      if (!name.startsWith(prefix)) {

        log.warn(
            "[es-driver] group template sweep skipped out-of-namespace template: slotId={}, template={}",
            slotId,
            name);
        continue;
      }
      try {
        client.indices().deleteIndexTemplate(d -> d.name(name));
      } catch (ElasticsearchException e) {
        if (e.status() == 404) {

          log.warn(
              "[es-driver] group template sweep delete not found (idempotent skip), template={}",
              name);
          continue;
        }
        throw new InternalErrorException(
            SlotErrorCode.DEPROVISION_FAILED, "delete template failed: " + name, e);
      } catch (java.io.IOException e) {
        throw new InternalErrorException(
            SlotErrorCode.DEPROVISION_FAILED, "delete template failed: " + name, e);
      }
    }
    log.info(
        "[es-driver] group templates swept: slotId={}, pattern={}, templates={}",
        slotId,
        pattern,
        swept);
  }

  static String groupHexOf(String resourceName) {
    if (resourceName == null || !resourceName.startsWith(SlotNameDeriver.GROUP_PREFIX)) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED,
          "resourceName does not carry group namespace: " + resourceName);
    }
    String rest = resourceName.substring(SlotNameDeriver.GROUP_PREFIX.length());
    int cut = rest.indexOf('-');
    String hex = cut < 0 ? rest : rest.substring(0, cut);
    if (hex.isEmpty()) {
      throw new InternalErrorException(
          SlotErrorCode.DEPROVISION_FAILED,
          "resourceName carries empty group hex: " + resourceName);
    }
    return hex;
  }
}
