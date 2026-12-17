use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct AuditEventView {
    #[serde(rename = "agentId", skip_serializing_if = "Option::is_none")]
    pub agent_id: Option<String>,
    #[serde(rename = "callerApp", skip_serializing_if = "Option::is_none")]
    pub caller_app: Option<String>,
    #[serde(rename = "callerRun", skip_serializing_if = "Option::is_none")]
    pub caller_run: Option<String>,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "detail", skip_serializing_if = "Option::is_none")]
    pub detail: Option<Box<models::JsonNode>>,
    #[serde(rename = "durationMs", skip_serializing_if = "Option::is_none")]
    pub duration_ms: Option<i64>,
    #[serde(rename = "eventType", skip_serializing_if = "Option::is_none")]
    pub event_type: Option<String>,
    #[serde(rename = "executionPool", skip_serializing_if = "Option::is_none")]
    pub execution_pool: Option<String>,
    #[serde(rename = "failureReason", skip_serializing_if = "Option::is_none")]
    pub failure_reason: Option<String>,
    #[serde(rename = "id", skip_serializing_if = "Option::is_none")]
    pub id: Option<i64>,
    #[serde(rename = "occurredAt", skip_serializing_if = "Option::is_none")]
    pub occurred_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "operator", skip_serializing_if = "Option::is_none")]
    pub operator: Option<String>,
    #[serde(rename = "outcome", skip_serializing_if = "Option::is_none")]
    pub outcome: Option<String>,
    #[serde(rename = "ownerUserId", skip_serializing_if = "Option::is_none")]
    pub owner_user_id: Option<String>,
    #[serde(rename = "resourceName", skip_serializing_if = "Option::is_none")]
    pub resource_name: Option<String>,
    #[serde(rename = "slotId", skip_serializing_if = "Option::is_none")]
    pub slot_id: Option<String>,
    #[serde(rename = "slotLifetimeMs", skip_serializing_if = "Option::is_none")]
    pub slot_lifetime_ms: Option<i64>,
    #[serde(rename = "snapshotId", skip_serializing_if = "Option::is_none")]
    pub snapshot_id: Option<String>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
    #[serde(rename = "triggerSource", skip_serializing_if = "Option::is_none")]
    pub trigger_source: Option<String>,
}

impl AuditEventView {
    pub fn new() -> AuditEventView {
        AuditEventView {
            agent_id: None,
            caller_app: None,
            caller_run: None,
            category: None,
            detail: None,
            duration_ms: None,
            event_type: None,
            execution_pool: None,
            failure_reason: None,
            id: None,
            occurred_at: None,
            operator: None,
            outcome: None,
            owner_user_id: None,
            resource_name: None,
            slot_id: None,
            slot_lifetime_ms: None,
            snapshot_id: None,
            tenant_id: None,
            trigger_source: None,
        }
    }
}
