use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct EsSeedSpec {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "seedDocs", skip_serializing_if = "Option::is_none")]
    pub seed_docs: Option<Vec<std::collections::HashMap<String, serde_json::Value>>>,
}

impl EsSeedSpec {
    pub fn new() -> EsSeedSpec {
        EsSeedSpec {
            category: None,
            seed_docs: None,
        }
    }
}
