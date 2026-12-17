use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct SlotView {
    #[serde(rename = "callerApp", skip_serializing_if = "Option::is_none")]
    pub caller_app: Option<String>,
    #[serde(rename = "callerRun", skip_serializing_if = "Option::is_none")]
    pub caller_run: Option<String>,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "connection", skip_serializing_if = "Option::is_none")]
    pub connection: Option<Box<models::ResourceConnection>>,
    #[serde(rename = "createdAt", skip_serializing_if = "Option::is_none")]
    pub created_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "credentials", skip_serializing_if = "Option::is_none")]
    pub credentials: Option<Box<models::SlotCredentials>>,
    #[serde(rename = "expiresAt", skip_serializing_if = "Option::is_none")]
    pub expires_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "ownerNickName", skip_serializing_if = "Option::is_none")]
    pub owner_nick_name: Option<String>,
    #[serde(rename = "ownerUsername", skip_serializing_if = "Option::is_none")]
    pub owner_username: Option<String>,
    #[serde(rename = "provider", skip_serializing_if = "Option::is_none")]
    pub provider: Option<bool>,
    #[serde(rename = "resourceName", skip_serializing_if = "Option::is_none")]
    pub resource_name: Option<String>,
    #[serde(rename = "site", skip_serializing_if = "Option::is_none")]
    pub site: Option<String>,
    #[serde(rename = "slotId", skip_serializing_if = "Option::is_none")]
    pub slot_id: Option<String>,
    #[serde(rename = "status", skip_serializing_if = "Option::is_none")]
    pub status: Option<Status>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
    #[serde(rename = "urls", skip_serializing_if = "Option::is_none")]
    pub urls: Option<std::collections::HashMap<String, String>>,
}

impl SlotView {
    pub fn new() -> SlotView {
        SlotView {
            caller_app: None,
            caller_run: None,
            category: None,
            connection: None,
            created_at: None,
            credentials: None,
            expires_at: None,
            owner_nick_name: None,
            owner_username: None,
            provider: None,
            resource_name: None,
            site: None,
            slot_id: None,
            status: None,
            tenant_id: None,
            urls: None,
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
