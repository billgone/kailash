use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct InstanceDescriptor {
    #[serde(rename = "activeSlots", skip_serializing_if = "Option::is_none")]
    pub active_slots: Option<i64>,
    #[serde(rename = "agentId", skip_serializing_if = "Option::is_none")]
    pub agent_id: Option<String>,
    #[serde(rename = "capacity", skip_serializing_if = "Option::is_none")]
    pub capacity: Option<i32>,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "endpoint", skip_serializing_if = "Option::is_none")]
    pub endpoint: Option<String>,
    #[serde(rename = "gauges", skip_serializing_if = "Option::is_none")]
    pub gauges: Option<std::collections::HashMap<String, i64>>,
    #[serde(rename = "healthy", skip_serializing_if = "Option::is_none")]
    pub healthy: Option<bool>,
    #[serde(rename = "lastProbeDetail", skip_serializing_if = "Option::is_none")]
    pub last_probe_detail: Option<String>,
    #[serde(rename = "lastProbedAt", skip_serializing_if = "Option::is_none")]
    pub last_probed_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "managementUrl", skip_serializing_if = "Option::is_none")]
    pub management_url: Option<String>,
    #[serde(rename = "name", skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(rename = "site", skip_serializing_if = "Option::is_none")]
    pub site: Option<String>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
    #[serde(rename = "version", skip_serializing_if = "Option::is_none")]
    pub version: Option<String>,
}

impl InstanceDescriptor {
    pub fn new() -> InstanceDescriptor {
        InstanceDescriptor {
            active_slots: None,
            agent_id: None,
            capacity: None,
            category: None,
            endpoint: None,
            gauges: None,
            healthy: None,
            last_probe_detail: None,
            last_probed_at: None,
            management_url: None,
            name: None,
            site: None,
            tenant_id: None,
            version: None,
        }
    }
}
