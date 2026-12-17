/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import java.util.Arrays;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

@Configuration(value = "metaEncryptionConfiguration", proxyBeanMethods = false)
@EnableConfigurationProperties(MetaEncryptionProperties.class)
public class MetaEncryptionInitializer {

  public static final String META_ENCRYPTION_INITIALIZER_BEAN = "metaEncryptionInitializer";

  @Bean
  static BeanFactoryPostProcessor metaEncryptionInitializerBeforeJpa() {
    return beanFactory -> {
      for (String name :
          beanFactory.getBeanNamesForType(
              LocalContainerEntityManagerFactoryBean.class, false, false)) {
        BeanDefinition definition =
            beanFactory.getBeanDefinition(BeanFactoryUtils.transformedBeanName(name));
        String[] existing = definition.getDependsOn();
        if (existing == null) {
          definition.setDependsOn(META_ENCRYPTION_INITIALIZER_BEAN);
        } else if (!Arrays.asList(existing).contains(META_ENCRYPTION_INITIALIZER_BEAN)) {
          String[] merged = Arrays.copyOf(existing, existing.length + 1);
          merged[existing.length] = META_ENCRYPTION_INITIALIZER_BEAN;
          definition.setDependsOn(merged);
        }
      }
    };
  }

  @Bean
  MetaTextEncryptor metaTextEncryptor(MetaEncryptionProperties properties) {
    return new MetaTextEncryptor(properties.getKey());
  }

  @Bean(name = META_ENCRYPTION_INITIALIZER_BEAN)
  MetaEncryptionInstaller installMetaEncryption(MetaTextEncryptor encryptor) {
    return new MetaEncryptionInstaller(encryptor);
  }

  static final class MetaEncryptionInstaller {
    MetaEncryptionInstaller(MetaTextEncryptor encryptor) {
      MetaTextEncryptor.install(encryptor);
    }
  }
}
