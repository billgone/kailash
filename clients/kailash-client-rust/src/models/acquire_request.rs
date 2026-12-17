use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct AcquireRequest {
    #[serde(rename = "clientId", skip_serializing_if = "Option::is_none")]
    pub client_id: Option<String>,
    #[serde(rename = "idempotencyKey", skip_serializing_if = "Option::is_none")]
    pub idempotency_key: Option<String>,
    #[serde(rename = "snapshotId", skip_serializing_if = "Option::is_none")]
    pub snapshot_id: Option<String>,
    #[serde(rename = "spec")]
    pub spec: Box<models::SlotSpec>,
    #[serde(rename = "whenFull", skip_serializing_if = "Option::is_none")]
    pub when_full: Option<WhenFull>,
}

impl AcquireRequest {
    pub fn new(spec: models::SlotSpec) -> AcquireRequest {
        AcquireRequest {
            client_id: None,
            idempotency_key: None,
            snapshot_id: None,
            spec: Box::new(spec),
            when_full: None,
        }
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash, Serialize, Deserialize)]
pub enum WhenFull {
    #[serde(rename = "FAIL_FAST")]
    FailFast,
    #[serde(rename = "WAIT")]
    Wait,
}

impl Default for WhenFull {
    fn default() -> WhenFull {
        Self::FailFast
    }
}
