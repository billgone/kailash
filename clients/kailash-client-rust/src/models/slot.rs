use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct Slot {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "connection", skip_serializing_if = "Option::is_none")]
    pub connection: Option<Box<models::ResourceConnection>>,
    #[serde(rename = "credentials", skip_serializing_if = "Option::is_none")]
    pub credentials: Option<Box<models::SlotCredentials>>,
    #[serde(rename = "expiresAt")]
    pub expires_at: chrono::DateTime<chrono::FixedOffset>,
    #[serde(rename = "instance", skip_serializing_if = "Option::is_none")]
    pub instance: Option<Box<models::InstanceDescriptor>>,
    #[serde(rename = "provider", skip_serializing_if = "Option::is_none")]
    pub provider: Option<bool>,
    #[serde(rename = "resourceName")]
    pub resource_name: String,
    #[serde(rename = "site", skip_serializing_if = "Option::is_none")]
    pub site: Option<String>,
    #[serde(rename = "slotId")]
    pub slot_id: String,
    #[serde(rename = "status", skip_serializing_if = "Option::is_none")]
    pub status: Option<Status>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
    #[serde(rename = "urls", skip_serializing_if = "Option::is_none")]
    pub urls: Option<std::collections::HashMap<String, String>>,
}

impl Slot {
    pub fn new(
        expires_at: chrono::DateTime<chrono::FixedOffset>,
        resource_name: String,
        slot_id: String,
    ) -> Slot {
        Slot {
            category: None,
            connection: None,
            credentials: None,
            expires_at,
            instance: None,
            provider: None,
            resource_name,
            site: None,
            slot_id,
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
