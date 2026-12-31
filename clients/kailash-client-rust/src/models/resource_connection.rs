use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "category")]
pub enum ResourceConnection {
    #[serde(rename = "chrome")]
    Chrome(Box<models::ChromeConnection>),
    #[serde(rename = "demo")]
    Demo(Box<models::DemoConnection>),
    #[serde(rename = "elasticsearch")]
    Elasticsearch(Box<models::EsConnection>),
    #[serde(rename = "hatchet")]
    Hatchet(Box<models::HatchetConnection>),
    #[serde(rename = "minio")]
    Minio(Box<models::MinioConnection>),
    #[serde(rename = "mysql")]
    Mysql(Box<models::MysqlConnection>),
    #[serde(rename = "postgresql")]
    Postgresql(Box<models::PgConnection>),
    #[serde(rename = "rabbitmq")]
    Rabbitmq(Box<models::RabbitmqConnection>),
    #[serde(rename = "redis")]
    Redis(Box<models::RedisConnection>),
    #[serde(rename = "redis-ns")]
    RedisNs(Box<models::RedisNsConnection>),
    #[serde(rename = "redis-pinned")]
    RedisPinned(Box<models::RedisPinnedConnection>),
}

impl Default for ResourceConnection {
    fn default() -> Self {
        Self::Chrome(Default::default())
    }
}
