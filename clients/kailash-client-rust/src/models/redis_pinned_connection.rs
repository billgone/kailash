use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct RedisPinnedConnection {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "db", skip_serializing_if = "Option::is_none")]
    pub db: Option<i32>,
        #[serde(rename = "host", skip_serializing_if = "Option::is_none")]
    pub host: Option<String>,
        #[serde(rename = "port", skip_serializing_if = "Option::is_none")]
    pub port: Option<i32>,
        #[serde(rename = "scheme", skip_serializing_if = "Option::is_none")]
    pub scheme: Option<String>,
}

impl RedisPinnedConnection {
    pub fn new() -> RedisPinnedConnection {
        RedisPinnedConnection {
            category: None,
            db: None,
            host: None,
            port: None,
            scheme: None,
        }
    }
}
