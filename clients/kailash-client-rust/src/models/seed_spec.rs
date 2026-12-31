use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "category")]
pub enum SeedSpec {
    #[serde(rename = "demo")]
    Demo(Box<models::DemoSeedSpec>),
    #[serde(rename = "elasticsearch")]
    Elasticsearch(Box<models::EsSeedSpec>),
    #[serde(rename = "minio")]
    Minio(Box<models::MinioSeedSpec>),
    #[serde(rename = "mysql")]
    Mysql(Box<models::MysqlSeedSpec>),
    #[serde(rename = "postgresql")]
    Postgresql(Box<models::PgSeedSpec>),
    #[serde(rename = "rabbitmq")]
    Rabbitmq(Box<models::RabbitmqSeedSpec>),
    #[serde(rename = "redis")]
    Redis(Box<models::RedisSeedSpec>),
    #[serde(rename = "redis-ns")]
    RedisNs(Box<models::RedisNsSeedSpec>),
    #[serde(rename = "redis-pinned")]
    RedisPinned(Box<models::RedisPinnedSeedSpec>),
}

impl Default for SeedSpec {
    fn default() -> Self {
        Self::Demo(Default::default())
    }
}
