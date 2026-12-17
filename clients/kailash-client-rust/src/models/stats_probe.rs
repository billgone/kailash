use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct StatsProbe {
    #[serde(rename = "docCount", skip_serializing_if = "Option::is_none")]
    pub doc_count: Option<i64>,
    #[serde(rename = "extra", skip_serializing_if = "Option::is_none")]
    pub extra: Option<std::collections::HashMap<String, serde_json::Value>>,
    #[serde(rename = "sizeBytes", skip_serializing_if = "Option::is_none")]
    pub size_bytes: Option<String>,
    #[serde(rename = "slotId", skip_serializing_if = "Option::is_none")]
    pub slot_id: Option<String>,
}

impl StatsProbe {
    pub fn new() -> StatsProbe {
        StatsProbe {
            doc_count: None,
            extra: None,
            size_bytes: None,
            slot_id: None,
        }
    }
}
