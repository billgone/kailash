/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.kailash.agentcore.kernel.AgentKernel;
import com.wxcount.kailash.engine.agent.dispatch.AgentSlotDriverResolver;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.service.SeedLimitValidator;
import com.wxcount.kailash.engine.slot.service.SlotDriverResolver;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.Arrays;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode;
import org.springframework.data.web.config.SpringDataWebSettings;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class KailashEngineBeans {

  public static final String KAILASH_META_JSON_INITIALIZER_BEAN = "kailashMetaJsonInitializer";

  @Bean
  SeedLimitValidator seedLimitValidator(
      SeedLimitProperties properties, ObjectMapper objectMapper, JsonRpcServer jsonRpcServer) {
    return new SeedLimitValidator(properties, objectMapper, jsonRpcServer.maxMessageBytes());
  }

  @Bean
  SlotDriverResolver slotDriverResolver(
      InstanceService instanceService,
      AgentOperationService agentOperationService,
      ObjectMapper objectMapper,
      EmbeddedAgentProperties embeddedProperties,
      ObjectProvider<AgentKernel> embeddedKernel,
      ObjectProvider<InstanceCatalog> embeddedCatalog) {
    return new AgentSlotDriverResolver(
        instanceService,
        agentOperationService,
        objectMapper,
        embeddedProperties,
        embeddedKernel,
        embeddedCatalog);
  }

  @Bean
  SpringDataWebSettings springDataWebSettings() {
    return new SpringDataWebSettings(PageSerializationMode.VIA_DTO);
  }

  @Bean
  KailashMetaJsonInitializer kailashMetaJsonInitializer(ObjectMapper objectMapper) {
    return new KailashMetaJsonInitializer(
        objectMapper.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build());
  }

  @Bean
  static BeanFactoryPostProcessor kailashMetaJsonInitializerBeforeJpa() {
    return beanFactory -> {
      for (String name :
          beanFactory.getBeanNamesForType(
              LocalContainerEntityManagerFactoryBean.class, false, false)) {

        BeanDefinition definition =
            beanFactory.getBeanDefinition(BeanFactoryUtils.transformedBeanName(name));
        String[] existing = definition.getDependsOn();
        if (existing == null) {
          definition.setDependsOn("kailashMetaJsonInitializer");
        } else if (!Arrays.asList(existing).contains("kailashMetaJsonInitializer")) {

          String[] merged = Arrays.copyOf(existing, existing.length + 1);
          merged[existing.length] = "kailashMetaJsonInitializer";
          definition.setDependsOn(merged);
        }
      }
    };
  }

  static final class KailashMetaJsonInitializer {

    KailashMetaJsonInitializer(ObjectMapper objectMapper) {
      KailashMetaJson.install(objectMapper);
    }
  }
}
