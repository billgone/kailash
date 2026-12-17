/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsSpecTranslatorTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void shellParams_mapFieldByField_suffixValidated() {
    EsSlotSpec spec = new EsSlotSpec("logs", MAPPER.readTree("{}"), new EsSeedSpec(List.of()));
    ShellSpec shell = EsSpecTranslator.toShellSpec(spec);
    assertThat(shell.suffix()).isEqualTo("logs");
    assertThat(shell.createSchemaPrivilege()).isNull();
  }

  @Test
  void illegalSuffix_rejectedBeforeTouchingShellSpec() {
    EsSlotSpec spec =
        new EsSlotSpec("BAD SUFFIX", MAPPER.readTree("{}"), new EsSeedSpec(List.of()));
    assertThatThrownBy(() -> EsSpecTranslator.toShellSpec(spec))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("suffix");
  }

  @Test
  void seedPayload_carriesIndexConfigAndSeedDocs() {
    var indexConfig = MAPPER.readTree("{\"settings\":{\"number_of_shards\":1}}");
    List<Map<String, Object>> docs = List.of(Map.of("title", "hello"));
    EsSlotSpec spec = new EsSlotSpec("logs", indexConfig, new EsSeedSpec(docs));
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.indexConfig()).isEqualTo(indexConfig);
    assertThat(payload.seedDocs()).containsExactly(Map.of("title", "hello"));
  }

  @Test
  void seedPayload_structureOnly_keepsIndexConfigWithNullDocs() {
    var indexConfig = MAPPER.readTree("{\"mappings\":{}}");
    EsSlotSpec spec = new EsSlotSpec("logs", indexConfig, new EsSeedSpec(List.of()));
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.indexConfig()).isEqualTo(indexConfig);
    assertThat(payload.seedDocs()).isEmpty();
  }

  @Test
  void seedPayload_bareCreateForm_truePrecreateWithoutStructureYieldsEmptyPayload() {

    EsSlotSpec spec = new EsSlotSpec("logs", null, new EsSeedSpec(List.of()));
    spec.setPrecreateResource(true);
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.indexConfig()).isNull();
    assertThat(payload.seedDocs()).isEmpty();
  }

  @Test
  void seedPayload_nothingSet_returnsNull() {
    EsSlotSpec spec = new EsSlotSpec("logs", null, new EsSeedSpec(List.of()));
    assertThat(EsSpecTranslator.toSeedPayload(spec)).isNull();
  }

  @Test
  void seedPayload_carriesTemplates() {
    List<EsTemplateDeclaration> decls =
        List.of(
            new EsTemplateDeclaration("kb", "{\"index_patterns\":[\"kg-*\"],\"template\":{}}"),
            new EsTemplateDeclaration("metrics", "{\"index_patterns\":[\"kg-*\"]}"));
    EsSlotSpec spec = new EsSlotSpec("logs", null, new EsSeedSpec(List.of()), decls);
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.templates()).containsExactlyElementsOf(decls);
  }

  @Test
  void seedPayload_templatesOnly_yieldsNonNullPayload() {
    EsSlotSpec spec =
        new EsSlotSpec(
            "logs",
            null,
            new EsSeedSpec(List.of()),
            List.of(new EsTemplateDeclaration("kb", "{\"index_patterns\":[\"kg-*\"]}")));
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.indexConfig()).isNull();
    assertThat(payload.seedDocs()).isEmpty();
    assertThat(payload.templates()).hasSize(1);
  }

  @Test
  void seedPayload_illegalTemplateName_rejected() {
    EsSlotSpec spec =
        new EsSlotSpec(
            "logs",
            null,
            new EsSeedSpec(List.of()),
            List.of(new EsTemplateDeclaration("BAD NAME", "{\"index_patterns\":[\"kg-*\"]}")));
    assertThatThrownBy(() -> EsSpecTranslator.toSeedPayload(spec))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("BAD NAME");
  }

  @Test
  void seedPayload_templatesWithStructureAndSeed_allCarried() {
    var indexConfig = MAPPER.readTree("{\"settings\":{\"number_of_shards\":1}}");
    List<Map<String, Object>> docs = List.of(Map.of("title", "hello"));
    List<EsTemplateDeclaration> decls =
        List.of(new EsTemplateDeclaration("kb", "{\"index_patterns\":[\"kg-*\"]}"));
    EsSlotSpec spec = new EsSlotSpec("logs", indexConfig, new EsSeedSpec(docs), decls);
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(spec);
    assertThat(payload.indexConfig()).isEqualTo(indexConfig);
    assertThat(payload.seedDocs()).containsExactlyElementsOf(docs);
    assertThat(payload.templates()).containsExactlyElementsOf(decls);
  }

  @Test
  void groupPrefixPlaceholder_constantValue() {
    assertThat(EsTemplateDeclaration.GROUP_PREFIX_PLACEHOLDER).isEqualTo("{GROUP_PREFIX}");
  }

  @Test
  void seedPayload_carriesTemplates_withGroupPrefixPlaceholder_verbatim() {
    List<EsTemplateDeclaration> decls =
        List.of(
            new EsTemplateDeclaration(
                "kb", "{\"index_patterns\":[\"{GROUP_PREFIX}*\"],\"template\":{}}"));
    EsSlotSpec spec = new EsSlotSpec("logs", null, new EsSeedSpec(List.of()), decls);
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.templates()).containsExactlyElementsOf(decls);
    assertThat(payload.templates().get(0).body())
        .contains(EsTemplateDeclaration.GROUP_PREFIX_PLACEHOLDER);
  }

  @Test
  void noSuffix_withStructureOrTrueOrSeed_rejected() {
    EsSlotSpec withTrue = new EsSlotSpec(null, null, new EsSeedSpec(List.of()));
    withTrue.setPrecreateResource(Boolean.TRUE);
    assertThatThrownBy(() -> EsSpecTranslator.toShellSpec(withTrue))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource=true requires indexSuffix");

    EsSlotSpec withConfig =
        new EsSlotSpec(null, MAPPER.readTree("{\"mappings\":{}}"), new EsSeedSpec(List.of()));
    assertThatThrownBy(() -> EsSpecTranslator.toSeedPayload(withConfig))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("indexConfig requires indexSuffix");

    EsSlotSpec withSeed =
        new EsSlotSpec(null, null, new EsSeedSpec(List.of(Map.of("content", "x"))));
    assertThatThrownBy(() -> EsSpecTranslator.toSeedPayload(withSeed))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("seed requires indexSuffix");
  }

  @Test
  void seedPayload_twoArgMerge_structureFromPersistedDataFromRequest() {

    var persistedConfig = MAPPER.readTree("{\"settings\":{\"number_of_shards\":2}}");
    EsSlotSpec persisted = new EsSlotSpec("logs", persistedConfig, new EsSeedSpec(List.of()));
    List<Map<String, Object>> docs = List.of(Map.of("k", "v"));
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload(persisted, new EsSeedSpec(docs));
    assertThat(payload.indexConfig()).isEqualTo(persistedConfig);
    assertThat(payload.seedDocs()).containsExactly(Map.of("k", "v"));
  }

  @Test
  void seedPayload_twoArgMerge_emptyRequest_returnsNull() {

    EsSlotSpec persisted = new EsSlotSpec("logs", MAPPER.readTree("{}"), new EsSeedSpec(List.of()));
    assertThat(EsSpecTranslator.toSeedPayload(persisted, new EsSeedSpec(List.of()))).isNull();
    assertThat(EsSpecTranslator.toSeedPayload(persisted, null)).isNull();
  }

  @Test
  void seedPayload_twoArgDirect_bothEmpty_returnsNull() {

    assertThat(EsSpecTranslator.toSeedPayload((JsonNode) null, (EsSeedSpec) null)).isNull();
    assertThat(EsSpecTranslator.toSeedPayload((JsonNode) null, new EsSeedSpec(List.of()))).isNull();
  }

  @Test
  void seedPayload_twoArgDirect_nullConfigWithDocs_yieldsPayload() {
    List<Map<String, Object>> docs = List.of(Map.of("k", "v"));
    EsSeedPayload payload = EsSpecTranslator.toSeedPayload((JsonNode) null, new EsSeedSpec(docs));

    assertThat(payload).isNotNull();
    assertThat(payload.indexConfig()).isNull();
    assertThat(payload.seedDocs()).containsExactly(Map.of("k", "v"));
  }

  @Test
  void suffixValidator_tooLong_rejected() {

    assertThatThrownBy(() -> EsIndexSuffixValidator.validate("a".repeat(250), "indexSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("too long");
  }

  @Test
  void suffixValidator_blank_rejectedWithBlankMessage() {

    assertThatThrownBy(() -> EsIndexSuffixValidator.validate(null, "indexSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("indexSuffix must not be blank");
    assertThatThrownBy(() -> EsIndexSuffixValidator.validate("", "indexSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("indexSuffix must not be blank");
  }

  @Test
  void suffixValidator_illegalChar_rejectedWithThreePartMessage() {

    assertThatThrownBy(() -> EsIndexSuffixValidator.validate("-abc", "indexSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("indexSuffix '-abc' is invalid:")
        .hasMessageContaining("use lowercase/digits/_/-");
    assertThatThrownBy(() -> EsIndexSuffixValidator.validate("a/b", "indexSuffix"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void suffixValidator_validForm_passes() {
    assertThat(EsIndexSuffixValidator.validate("it_x-1", "indexSuffix")).isEqualTo("it_x-1");
  }
}
