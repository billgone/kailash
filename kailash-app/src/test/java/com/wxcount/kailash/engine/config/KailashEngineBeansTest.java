/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.GenericBeanDefinition;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class KailashEngineBeansTest {

  private Object previousMapper;

  @AfterEach
  void restoreMetaJsonHolder() throws Exception {
    java.lang.reflect.Field field = KailashMetaJson.class.getDeclaredField("mapper");
    field.setAccessible(true);
    field.set(null, previousMapper);
  }

  private static DefaultListableBeanFactory beanFactoryWithEmf(GenericBeanDefinition emf) {
    DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
    beanFactory.registerBeanDefinition("entityManagerFactory", emf);
    return beanFactory;
  }

  private static GenericBeanDefinition emfDefinition() {
    GenericBeanDefinition definition = new GenericBeanDefinition();
    definition.setBeanClass(LocalContainerEntityManagerFactoryBean.class);
    return definition;
  }

  @Test
  void emfWithoutDependsOn_getsInitializer() {
    GenericBeanDefinition emf = emfDefinition();
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa()
        .postProcessBeanFactory(beanFactoryWithEmf(emf));
    assertThat(emf.getDependsOn()).containsExactly("kailashMetaJsonInitializer");
  }

  @Test
  void emfWithExistingDependsOn_appendsKeepingFlyway() {

    GenericBeanDefinition emf = emfDefinition();
    emf.setDependsOn("flywayInitializer");
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa()
        .postProcessBeanFactory(beanFactoryWithEmf(emf));
    assertThat(emf.getDependsOn())
        .containsExactly("flywayInitializer", "kailashMetaJsonInitializer");
  }

  @Test
  void emfAlreadyDependingOnInitializer_staysIdempotent() {
    GenericBeanDefinition emf = emfDefinition();
    emf.setDependsOn("kailashMetaJsonInitializer");
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa()
        .postProcessBeanFactory(beanFactoryWithEmf(emf));
    assertThat(emf.getDependsOn()).containsExactly("kailashMetaJsonInitializer");
  }

  @Test
  void nonEmfDefinitions_untouched() {
    GenericBeanDefinition emf = emfDefinition();
    DefaultListableBeanFactory beanFactory = beanFactoryWithEmf(emf);
    GenericBeanDefinition other = new GenericBeanDefinition();
    other.setBeanClass(String.class);
    beanFactory.registerBeanDefinition("someOtherBean", other);
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa().postProcessBeanFactory(beanFactory);
    assertThat(emf.getDependsOn()).containsExactly("kailashMetaJsonInitializer");
    assertThat(other.getDependsOn()).isNull();
  }

  @Test
  void productionInitializer_installsLenientPolymorphicMapper() throws Exception {

    ObjectMapper containerMapper =
        JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .registerSubtypes(EngineTestSlotSpec.class, EngineTestSeedSpec.class)
            .build();

    java.lang.reflect.Field field = KailashMetaJson.class.getDeclaredField("mapper");
    field.setAccessible(true);
    previousMapper = field.get(null);
    new KailashEngineBeans().kailashMetaJsonInitializer(containerMapper);
    ObjectMapper installed = KailashMetaJson.mapper();

    assertThat(installed.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES))
        .as("存储 mapper 必须宽容（容器 mapper rebuild 只关严格）")
        .isFalse();

    assertThat(containerMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES))
        .as("容器 mapper 不得被 initializer 改动")
        .isTrue();
    assertThat(installed).as("派生出新实例，不复用容器 mapper").isNotSameAs(containerMapper);

    SlotSpec back =
        installed.readValue(
            "{\"category\":\"engine-test\",\"resourceName\":\"r1\","
                + "\"seed\":{\"category\":\"engine-test\"}}",
            SlotSpec.class);
    assertThat(back).isInstanceOf(EngineTestSlotSpec.class);
    assertThat(((EngineTestSlotSpec) back).resourceName()).isEqualTo("r1");
    assertThat(back.seed()).isInstanceOf(EngineTestSeedSpec.class);
    assertThat(back.seed().category()).isEqualTo("engine-test");
  }

  @Test
  void legacyRowsWithStrayKeys_readBack() throws Exception {
    ObjectMapper containerMapper =
        JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .registerSubtypes(EngineTestSlotSpec.class, EngineTestSeedSpec.class)
            .build();

    java.lang.reflect.Field field = KailashMetaJson.class.getDeclaredField("mapper");
    field.setAccessible(true);
    previousMapper = field.get(null);
    new KailashEngineBeans().kailashMetaJsonInitializer(containerMapper);

    SlotSpec back =
        KailashMetaJson.mapper()
            .readValue(
                "{\"category\":\"engine-test\",\"resourceName\":\"legacy\","
                    + "\"seed\":{\"category\":\"engine-test\",\"empty\":false},"
                    + "\"empty\":false,\"idempotencyKey\":\"stray\"}",
                SlotSpec.class);
    assertThat(back).isInstanceOf(EngineTestSlotSpec.class);
    assertThat(((EngineTestSlotSpec) back).resourceName()).isEqualTo("legacy");
  }
}
