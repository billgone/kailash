use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct RedisConnection {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "channelPrefix", skip_serializing_if = "Option::is_none")]
    pub channel_prefix: Option<String>,
        #[serde(rename = "db", skip_serializing_if = "Option::is_none")]
    pub db: Option<i32>,
        #[serde(rename = "host", skip_serializing_if = "Option::is_none")]
    pub host: Option<String>,
        #[serde(rename = "port", skip_serializing_if = "Option::is_none")]
    pub port: Option<i32>,
        #[serde(rename = "scheme", skip_serializing_if = "Option::is_none")]
    pub scheme: Option<String>,
}

impl RedisConnection {
    pub fn new() -> RedisConnection {
        RedisConnection {
            category: None,
            channel_prefix: None,
            db: None,
            host: None,
            port: None,
            scheme: None,
        }
    }
}
