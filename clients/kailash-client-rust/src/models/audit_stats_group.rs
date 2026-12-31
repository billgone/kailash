use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct AuditStatsGroup {
    #[serde(rename = "acquireCount", skip_serializing_if = "Option::is_none")]
    pub acquire_count: Option<i64>,
    #[serde(
        rename = "acquireFailureCount",
        skip_serializing_if = "Option::is_none"
    )]
    pub acquire_failure_count: Option<i64>,
    #[serde(rename = "avgLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub avg_lifetime_ms: Option<i64>,
    #[serde(rename = "buckets", skip_serializing_if = "Option::is_none")]
    pub buckets: Option<Vec<models::AuditStatsBucket>>,
    #[serde(rename = "key", skip_serializing_if = "Option::is_none")]
    pub key: Option<String>,
    #[serde(rename = "maxLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub max_lifetime_ms: Option<i64>,
    #[serde(rename = "releaseCount", skip_serializing_if = "Option::is_none")]
    pub release_count: Option<i64>,
    #[serde(rename = "totalLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub total_lifetime_ms: Option<i64>,
}

impl AuditStatsGroup {
    pub fn new() -> AuditStatsGroup {
        AuditStatsGroup {
            acquire_count: None,
            acquire_failure_count: None,
            avg_lifetime_ms: None,
            buckets: None,
            key: None,
            max_lifetime_ms: None,
            release_count: None,
            total_lifetime_ms: None,
        }
    }
}
