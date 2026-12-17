use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct SlotStatsSample {
    #[serde(rename = "agentId", skip_serializing_if = "Option::is_none")]
    pub agent_id: Option<String>,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "docCount", skip_serializing_if = "Option::is_none")]
    pub doc_count: Option<i64>,
    #[serde(rename = "extra", skip_serializing_if = "Option::is_none")]
    pub extra: Option<Box<models::JsonNode>>,
    #[serde(rename = "owner", skip_serializing_if = "Option::is_none")]
    pub owner: Option<String>,
    #[serde(rename = "sampledAt", skip_serializing_if = "Option::is_none")]
    pub sampled_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "sizeBytes", skip_serializing_if = "Option::is_none")]
    pub size_bytes: Option<String>,
    #[serde(rename = "slotId", skip_serializing_if = "Option::is_none")]
    pub slot_id: Option<String>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
}

impl SlotStatsSample {
    pub fn new() -> SlotStatsSample {
        SlotStatsSample {
            agent_id: None,
            category: None,
            doc_count: None,
            extra: None,
            owner: None,
            sampled_at: None,
            size_bytes: None,
            slot_id: None,
            tenant_id: None,
        }
    }
}
