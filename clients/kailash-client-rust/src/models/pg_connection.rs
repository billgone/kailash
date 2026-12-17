use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct PgConnection {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "database", skip_serializing_if = "Option::is_none")]
    pub database: Option<String>,
        #[serde(rename = "host", skip_serializing_if = "Option::is_none")]
    pub host: Option<String>,
        #[serde(rename = "parameters", skip_serializing_if = "Option::is_none")]
    pub parameters: Option<std::collections::HashMap<String, String>>,
        #[serde(rename = "port", skip_serializing_if = "Option::is_none")]
    pub port: Option<i32>,
        #[serde(rename = "scheme", skip_serializing_if = "Option::is_none")]
    pub scheme: Option<String>,
        #[serde(rename = "searchPath", skip_serializing_if = "Option::is_none")]
    pub search_path: Option<String>,
}

impl PgConnection {
    pub fn new() -> PgConnection {
        PgConnection {
            category: None,
            database: None,
            host: None,
            parameters: None,
            port: None,
            scheme: None,
            search_path: None,
        }
    }
}
