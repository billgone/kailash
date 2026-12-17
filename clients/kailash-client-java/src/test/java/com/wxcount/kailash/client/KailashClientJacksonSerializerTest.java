/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client;

import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("KailashClientJacksonSerializer")
class KailashClientJacksonSerializerTest {

  private static final String SLOT_JSON =
      "{\"slotId\":\"kg_ab12cd34\",\"category\":\"client-test\",\"resourceName\":\"kg_ab12cd34_demo\","
          + "\"connection\":{\"category\":\"client-test\",\"scheme\":\"http\",\"host\":\"10.0.0.5\","
          + "\"port\":9200},"
          + "\"urls\":{\"jdbc\":\"jdbc:postgresql://10.0.0.5:15432/kailash\"},"
          + "\"status\":\"PROVISIONED\"}";

  private static final String SLOT_JSON_UNKNOWN_CATEGORY =
      "{\"slotId\":\"kg_ab12cd34\",\"category\":\"not-on-classpath\","
          + "\"resourceName\":\"kg_ab12cd34_demo\","
          + "\"connection\":{\"category\":\"not-on-classpath\",\"scheme\":\"http\","
          + "\"host\":\"10.0.0.5\",\"port\":9200},"
          + "\"urls\":{\"jdbc\":\"jdbc:postgresql://10.0.0.5:15432/kailash\"},"
          + "\"status\":\"PROVISIONED\"}";

  @Test
  @DisplayName("seam: 显式报到单 → connection 子类注册，反序列化落具体类型（host/port 可读）")
  void buildMapper_withModule_registersConnectionSubtype() {
    SpecModule module =
        ServiceLoader.load(SpecModule.class).findFirst().orElseThrow(AssertionError::new);
    ObjectMapper mapper = KailashClientJacksonSerializer.buildMapper(List.of(module));

    Slot slot = mapper.readValue(SLOT_JSON, Slot.class);

    assertThat(slot.connection()).isNotNull();
    assertThat(slot.connection().category()).isEqualTo("client-test");
    assertThat(slot.connection().host()).isEqualTo("10.0.0.5");
    assertThat(slot.connection().port()).isEqualTo(9200);
    assertThat(slot.urls()).containsEntry("jdbc", "jdbc:postgresql://10.0.0.5:15432/kailash");
  }

  @Test
  @DisplayName("seam: 空注册（无插件 sdk classpath）→ connection 落 null 不抛，其余字段不受影响")
  void buildMapper_emptyRegistry_connectionDegradesToNull() {
    ObjectMapper mapper = KailashClientJacksonSerializer.buildMapper(List.of());

    Slot slot = mapper.readValue(SLOT_JSON, Slot.class);

    assertThat(slot.connection()).isNull();
    assertThat(slot.slotId()).isEqualTo("kg_ab12cd34");
    assertThat(slot.urls()).containsEntry("jdbc", "jdbc:postgresql://10.0.0.5:15432/kailash");
  }

  @Test
  @DisplayName("INSTANCE 默认路径：ServiceLoader 发现桩报到单 → connection 落具体类型")
  void instance_defaultPath_discoversModulesViaServiceLoader() {
    Slot slot = KailashClientJacksonSerializer.INSTANCE.deserialize(SLOT_JSON, Slot.class);

    assertThat(slot.connection()).isNotNull();
    assertThat(slot.connection().category()).isEqualTo("client-test");
    assertThat(slot.connection().host()).isEqualTo("10.0.0.5");
  }

  @Test
  @DisplayName("seam: 非空注册 + payload 未知 category → connection 落 null 不抛（注册罩不住该 category 的退化）")
  void buildMapper_withModule_unknownCategory_connectionDegradesToNull() {
    SpecModule module =
        ServiceLoader.load(SpecModule.class).findFirst().orElseThrow(AssertionError::new);
    ObjectMapper mapper = KailashClientJacksonSerializer.buildMapper(List.of(module));

    Slot slot = mapper.readValue(SLOT_JSON_UNKNOWN_CATEGORY, Slot.class);

    assertThat(slot.connection()).isNull();
    assertThat(slot.slotId()).isEqualTo("kg_ab12cd34");
    assertThat(slot.urls()).containsEntry("jdbc", "jdbc:postgresql://10.0.0.5:15432/kailash");
  }
}
