use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct HealthProbe {
    #[serde(rename = "healthDetail", skip_serializing_if = "Option::is_none")]
    pub health_detail: Option<String>,
    #[serde(rename = "probedAt", skip_serializing_if = "Option::is_none")]
    pub probed_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "slotId", skip_serializing_if = "Option::is_none")]
    pub slot_id: Option<String>,
    #[serde(rename = "status", skip_serializing_if = "Option::is_none")]
    pub status: Option<Status>,
}

impl HealthProbe {
    pub fn new() -> HealthProbe {
        HealthProbe {
            health_detail: None,
            probed_at: None,
            slot_id: None,
            status: None,
        }
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash, Serialize, Deserialize)]
pub enum Status {
    #[serde(rename = "ALLOCATING")]
    Allocating,
    #[serde(rename = "ALLOCATED")]
    Allocated,
    #[serde(rename = "PROVISIONING")]
    Provisioning,
    #[serde(rename = "PROVISIONED")]
    Provisioned,
    #[serde(rename = "FAILED")]
    Failed,
    #[serde(rename = "RELEASING")]
    Releasing,
    #[serde(rename = "SNAPSHOTTING")]
    Snapshotting,
    #[serde(rename = "RESTORING")]
    Restoring,
}

impl Default for Status {
    fn default() -> Status {
        Self::Allocating
    }
}
