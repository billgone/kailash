use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct UsageSummaryView {
    #[serde(rename = "acquireCount", skip_serializing_if = "Option::is_none")]
    pub acquire_count: Option<i64>,
    #[serde(
        rename = "acquireFailureCount",
        skip_serializing_if = "Option::is_none"
    )]
    pub acquire_failure_count: Option<i64>,
    #[serde(rename = "avgLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub avg_lifetime_ms: Option<i64>,
    #[serde(rename = "latestHour", skip_serializing_if = "Option::is_none")]
    pub latest_hour: Option<Box<models::LatestHour>>,
    #[serde(rename = "maxLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub max_lifetime_ms: Option<i64>,
    #[serde(rename = "ownerUserId", skip_serializing_if = "Option::is_none")]
    pub owner_user_id: Option<String>,
    #[serde(rename = "releaseCount", skip_serializing_if = "Option::is_none")]
    pub release_count: Option<i64>,
    #[serde(rename = "snapshotBytesTotal", skip_serializing_if = "Option::is_none")]
    pub snapshot_bytes_total: Option<i64>,
    #[serde(rename = "snapshotCount", skip_serializing_if = "Option::is_none")]
    pub snapshot_count: Option<i64>,
    #[serde(rename = "totalLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub total_lifetime_ms: Option<i64>,
    #[serde(rename = "username", skip_serializing_if = "Option::is_none")]
    pub username: Option<String>,
}

impl UsageSummaryView {
    pub fn new() -> UsageSummaryView {
        UsageSummaryView {
            acquire_count: None,
            acquire_failure_count: None,
            avg_lifetime_ms: None,
            latest_hour: None,
            max_lifetime_ms: None,
            owner_user_id: None,
            release_count: None,
            snapshot_bytes_total: None,
            snapshot_count: None,
            total_lifetime_ms: None,
            username: None,
        }
    }
}
