use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct BindingDecl {
    #[serde(rename = "arguments", skip_serializing_if = "Option::is_none")]
    pub arguments: Option<std::collections::HashMap<String, serde_json::Value>>,
    #[serde(rename = "destination")]
    pub destination: String,
    #[serde(rename = "routingKey", skip_serializing_if = "Option::is_none")]
    pub routing_key: Option<String>,
    #[serde(rename = "source")]
    pub source: String,
}

impl BindingDecl {
        pub fn new(destination: String, source: String) -> BindingDecl {
        BindingDecl {
            arguments: None,
            destination,
            routing_key: None,
            source,
        }
    }
}
