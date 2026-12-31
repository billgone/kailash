use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "category")]
pub enum SlotSpec {
    #[serde(rename = "chrome")]
    Chrome(Box<models::ChromeSlotSpec>),
    #[serde(rename = "demo")]
    Demo(Box<models::DemoSlotSpec>),
    #[serde(rename = "elasticsearch")]
    Elasticsearch(Box<models::EsSlotSpec>),
    #[serde(rename = "hatchet")]
    Hatchet(Box<models::HatchetSlotSpec>),
    #[serde(rename = "minio")]
    Minio(Box<models::MinioSlotSpec>),
    #[serde(rename = "mysql")]
    Mysql(Box<models::MysqlSlotSpec>),
    #[serde(rename = "postgresql")]
    Postgresql(Box<models::PgSlotSpec>),
    #[serde(rename = "rabbitmq")]
    Rabbitmq(Box<models::RabbitmqSlotSpec>),
    #[serde(rename = "redis")]
    Redis(Box<models::RedisSlotSpec>),
    #[serde(rename = "redis-ns")]
    RedisNs(Box<models::RedisNsSlotSpec>),
    #[serde(rename = "redis-pinned")]
    RedisPinned(Box<models::RedisPinnedSlotSpec>),
}

impl Default for SlotSpec {
    fn default() -> Self {
        Self::Chrome(Default::default())
    }
}
