/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioSlotSpecTest {

  private static JsonMapper mapper() {
    return JsonMapper.builder().registerSubtypes(MinioSlotSpec.class, MinioSeedSpec.class).build();
  }

  @Test
  void jsonRoundTrip_full() {
    MinioSlotSpec spec =
        new MinioSlotSpec(
            "main",
            new MinioSeedSpec(
                List.of(new MinioSeedSpec.Entry("a.txt", "hi".getBytes(), "text/plain"))));
    spec.setRequestedCredentials(new SlotCredentials("g-u", "g-p", null));
    spec.setPrecreateResource(Boolean.TRUE);

    String json = mapper().writeValueAsString(spec);
    assertThat(json).contains("\"category\":\"minio\"").contains("\"bucket\":\"main\"");

    SlotSpec back = mapper().readValue(json, SlotSpec.class);
    assertThat(back).isInstanceOf(MinioSlotSpec.class);
    MinioSlotSpec mb = (MinioSlotSpec) back;
    assertThat(mb.bucket()).isEqualTo("main");
    assertThat(mb.seed().entries()).hasSize(1);
    assertThat(mb.requestedCredentials().username()).isEqualTo("g-u");
    assertThat(mb.precreateResource()).isTrue();
    assertThat(mb.category()).isEqualTo("minio");
    assertThat(mb.resourceName("slot-1")).isEqualTo("minio-bucket-slot-1");
  }

  @Test
  void nestedSeed_withoutCategoryDiscriminator_deserializes() {

    String json =
        "{\"category\":\"minio\",\"bucket\":\"main\",\"seed\":{\"entries\":"
            + "[{\"objectKey\":\"k\",\"content\":\"aGk=\"}]}}";
    SlotSpec back = mapper().readValue(json, SlotSpec.class);
    assertThat(((MinioSlotSpec) back).seed().entries()).hasSize(1);
  }

  @Test
  void invalidBucket_constructorFailsFast() {
    assertThatThrownBy(() -> new MinioSlotSpec("Bad_Name", null))
        .isInstanceOf(BadRequestException.class);
  }
}
