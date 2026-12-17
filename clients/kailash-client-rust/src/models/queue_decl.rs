use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct QueueDecl {
    #[serde(rename = "arguments", skip_serializing_if = "Option::is_none")]
    pub arguments: Option<std::collections::HashMap<String, serde_json::Value>>,
    #[serde(rename = "autoDelete", skip_serializing_if = "Option::is_none")]
    pub auto_delete: Option<bool>,
    #[serde(rename = "durable", skip_serializing_if = "Option::is_none")]
    pub durable: Option<bool>,
    #[serde(rename = "exclusive", skip_serializing_if = "Option::is_none")]
    pub exclusive: Option<bool>,
    #[serde(rename = "name")]
    pub name: String,
}

impl QueueDecl {
        pub fn new(name: String) -> QueueDecl {
        QueueDecl {
            arguments: None,
            auto_delete: None,
            durable: None,
            exclusive: None,
            name,
        }
    }
}
