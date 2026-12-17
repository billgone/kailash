use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct MysqlConnection {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "database", skip_serializing_if = "Option::is_none")]
    pub database: Option<String>,
        #[serde(rename = "host", skip_serializing_if = "Option::is_none")]
    pub host: Option<String>,
        #[serde(rename = "port", skip_serializing_if = "Option::is_none")]
    pub port: Option<i32>,
        #[serde(rename = "scheme", skip_serializing_if = "Option::is_none")]
    pub scheme: Option<String>,
}

impl MysqlConnection {
    pub fn new() -> MysqlConnection {
        MysqlConnection {
            category: None,
            database: None,
            host: None,
            port: None,
            scheme: None,
        }
    }
}
