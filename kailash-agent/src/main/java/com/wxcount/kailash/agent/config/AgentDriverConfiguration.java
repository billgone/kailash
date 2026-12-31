/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.kailash.plugin.chrome.driver.ChromeCdpAdmin;
import com.wxcount.kailash.plugin.chrome.driver.ChromePluginProperties;
import com.wxcount.kailash.plugin.chrome.driver.ChromeSlotDriver;
import com.wxcount.kailash.plugin.demo.driver.DemoPluginProperties;
import com.wxcount.kailash.plugin.demo.driver.DemoSlotDriver;
import com.wxcount.kailash.plugin.es.driver.ElasticsearchSlotDriver;
import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetInstanceClients;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetPluginProperties;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSchedulerPartitionAssigner;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSlotDriver;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSnapshotSupport;
import com.wxcount.kailash.plugin.minio.driver.MinioPluginProperties;
import com.wxcount.kailash.plugin.minio.driver.MinioSlotDriver;
import com.wxcount.kailash.plugin.mysql.driver.MysqlPluginProperties;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSlotDriver;
import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
import com.wxcount.kailash.plugin.pg.driver.PostgresSlotDriver;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSlotDriver;
import com.wxcount.kailash.plugin.redis.driver.RedisPluginProperties;
import com.wxcount.kailash.plugin.redis.driver.RedisSlotDriver;
import com.wxcount.kailash.plugin.redisns.driver.RedisNsPluginProperties;
import com.wxcount.kailash.plugin.redisns.driver.RedisNsSlotDriver;
import com.wxcount.kailash.plugin.redispinned.driver.RedisPinnedPluginProperties;
import com.wxcount.kailash.plugin.redispinned.driver.RedisPinnedSlotDriver;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({
  PgPluginProperties.class,
  EsPluginProperties.class,
  RedisPluginProperties.class,
  RedisPinnedPluginProperties.class,
  RedisNsPluginProperties.class,
  MysqlPluginProperties.class,
  MinioPluginProperties.class,
  RabbitmqPluginProperties.class,
  HatchetPluginProperties.class,
  ChromePluginProperties.class,
  DemoPluginProperties.class
})

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentDriverConfiguration {

  @Bean
  PostgresSlotDriver pgSlotDriver(
      InstanceCatalog catalog,
      PgPluginProperties properties,
      CredentialGroupMembership groupMembership,
      SnapshotStore snapshotStore,
      MeterRegistry meterRegistry) {
    return new PostgresSlotDriver(
        catalog, groupMembership, properties, snapshotStore, meterRegistry);
  }

  @Bean
  ElasticsearchSlotDriver esSlotDriver(
      InstanceCatalog catalog,
      EsPluginProperties properties,
      CredentialGroupMembership groupMembership,
      SnapshotStore snapshotStore) {
    return new ElasticsearchSlotDriver(catalog, groupMembership, properties, snapshotStore);
  }

  @Bean
  RedisSlotDriver redisSlotDriver(
      InstanceCatalog catalog, SnapshotStore snapshotStore, RedisPluginProperties properties) {
    return new RedisSlotDriver(catalog, snapshotStore, properties);
  }

  @Bean
  RedisPinnedSlotDriver redisPinnedSlotDriver(
      InstanceCatalog catalog,
      SnapshotStore snapshotStore,
      RedisPinnedPluginProperties properties) {
    return new RedisPinnedSlotDriver(catalog, snapshotStore, properties);
  }

  @Bean
  RedisNsSlotDriver redisNsSlotDriver(
      InstanceCatalog catalog, SnapshotStore snapshotStore, RedisNsPluginProperties properties) {
    return new RedisNsSlotDriver(catalog, snapshotStore, properties);
  }

  @Bean
  MysqlSlotDriver mysqlSlotDriver(
      InstanceCatalog catalog,
      MysqlPluginProperties properties,
      CredentialGroupMembership groupMembership,
      SnapshotStore snapshotStore) {
    return new MysqlSlotDriver(catalog, groupMembership, properties, snapshotStore);
  }

  @Bean
  MinioSlotDriver minioSlotDriver(
      InstanceCatalog catalog,
      MinioPluginProperties properties,
      CredentialGroupMembership groupMembership,
      SnapshotStore snapshotStore) {
    return new MinioSlotDriver(catalog, groupMembership, properties, snapshotStore);
  }

  @Bean
  RabbitmqSlotDriver rabbitmqSlotDriver(
      InstanceCatalog catalog,
      RabbitmqPluginProperties properties,
      CredentialGroupMembership groupMembership,
      SnapshotStore snapshotStore) {
    return new RabbitmqSlotDriver(catalog, groupMembership, properties, snapshotStore);
  }

  @Bean(destroyMethod = "close")
  HatchetInstanceClients hatchetInstanceClients() {
    return new HatchetInstanceClients();
  }

  @Bean(destroyMethod = "close")
  HatchetSchedulerPartitionAssigner hatchetSchedulerPartitionAssigner() {
    return new HatchetSchedulerPartitionAssigner();
  }

  @Bean(destroyMethod = "close")
  HatchetSnapshotSupport hatchetSnapshotSupport(
      HatchetInstanceClients instanceClients, SnapshotStore snapshotStore) {
    return new HatchetSnapshotSupport(snapshotStore, instanceClients);
  }

  @Bean
  HatchetSlotDriver hatchetSlotDriver(
      InstanceCatalog catalog,
      HatchetPluginProperties properties,
      HatchetInstanceClients instanceClients,
      HatchetSnapshotSupport snapshotSupport,
      HatchetSchedulerPartitionAssigner partitionAssigner) {
    return new HatchetSlotDriver(
        catalog, properties, instanceClients, snapshotSupport, partitionAssigner);
  }

  @Bean
  ChromeCdpAdmin chromeCdpAdmin(ChromePluginProperties properties) {
    return new ChromeCdpAdmin(properties);
  }

  @Bean
  ChromeSlotDriver chromeSlotDriver(
      InstanceCatalog catalog, ChromePluginProperties properties, ChromeCdpAdmin admin) {
    return new ChromeSlotDriver(catalog, properties, admin);
  }

  @Bean
  DemoSlotDriver demoSlotDriver(DemoPluginProperties properties) {
    return new DemoSlotDriver(properties);
  }
}
