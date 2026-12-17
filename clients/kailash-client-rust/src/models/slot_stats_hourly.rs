use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct SlotStatsHourly {
    #[serde(rename = "agentId", skip_serializing_if = "Option::is_none")]
    pub agent_id: Option<String>,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "docCountLastSum", skip_serializing_if = "Option::is_none")]
    pub doc_count_last_sum: Option<i64>,
    #[serde(rename = "docCountMax", skip_serializing_if = "Option::is_none")]
    pub doc_count_max: Option<i64>,
    #[serde(rename = "hourBucket", skip_serializing_if = "Option::is_none")]
    pub hour_bucket: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "owner", skip_serializing_if = "Option::is_none")]
    pub owner: Option<String>,
    #[serde(rename = "sampleCount", skip_serializing_if = "Option::is_none")]
    pub sample_count: Option<i64>,
    #[serde(rename = "slotCount", skip_serializing_if = "Option::is_none")]
    pub slot_count: Option<i64>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
}

impl SlotStatsHourly {
    pub fn new() -> SlotStatsHourly {
        SlotStatsHourly {
            agent_id: None,
            category: None,
            doc_count_last_sum: None,
            doc_count_max: None,
            hour_bucket: None,
            owner: None,
            sample_count: None,
            slot_count: None,
            tenant_id: None,
        }
    }
}
