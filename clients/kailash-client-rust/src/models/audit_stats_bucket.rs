use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct AuditStatsBucket {
    #[serde(rename = "acquireCount", skip_serializing_if = "Option::is_none")]
    pub acquire_count: Option<i64>,
    #[serde(
        rename = "acquireFailureCount",
        skip_serializing_if = "Option::is_none"
    )]
    pub acquire_failure_count: Option<i64>,
    #[serde(rename = "avgLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub avg_lifetime_ms: Option<i64>,
    #[serde(rename = "bucketStart", skip_serializing_if = "Option::is_none")]
    pub bucket_start: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "maxLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub max_lifetime_ms: Option<i64>,
    #[serde(rename = "releaseCount", skip_serializing_if = "Option::is_none")]
    pub release_count: Option<i64>,
    #[serde(rename = "totalLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub total_lifetime_ms: Option<i64>,
}

impl AuditStatsBucket {
    pub fn new() -> AuditStatsBucket {
        AuditStatsBucket {
            acquire_count: None,
            acquire_failure_count: None,
            avg_lifetime_ms: None,
            bucket_start: None,
            max_lifetime_ms: None,
            release_count: None,
            total_lifetime_ms: None,
        }
    }
}
