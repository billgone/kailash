use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct ChromeConnection {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "host", skip_serializing_if = "Option::is_none")]
    pub host: Option<String>,
        #[serde(rename = "path", skip_serializing_if = "Option::is_none")]
    pub path: Option<String>,
        #[serde(rename = "port", skip_serializing_if = "Option::is_none")]
    pub port: Option<i32>,
        #[serde(rename = "scheme", skip_serializing_if = "Option::is_none")]
    pub scheme: Option<String>,
}

impl ChromeConnection {
    pub fn new() -> ChromeConnection {
        ChromeConnection {
            category: None,
            host: None,
            path: None,
            port: None,
            scheme: None,
        }
    }
}
