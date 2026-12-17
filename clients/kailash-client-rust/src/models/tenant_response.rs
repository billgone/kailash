use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct TenantResponse {
    #[serde(rename = "createdAt", skip_serializing_if = "Option::is_none")]
    pub created_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "providerFallback", skip_serializing_if = "Option::is_none")]
    pub provider_fallback: Option<bool>,
    #[serde(rename = "providerSlotQuota", skip_serializing_if = "Option::is_none")]
    pub provider_slot_quota: Option<i32>,
    #[serde(rename = "sitePriority", skip_serializing_if = "Option::is_none")]
    pub site_priority: Option<Vec<String>>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
    #[serde(rename = "updatedAt", skip_serializing_if = "Option::is_none")]
    pub updated_at: Option<chrono::DateTime<chrono::FixedOffset>>,
}

impl TenantResponse {
    pub fn new() -> TenantResponse {
        TenantResponse {
            created_at: None,
            provider_fallback: None,
            provider_slot_quota: None,
            site_priority: None,
            tenant_id: None,
            updated_at: None,
        }
    }
}
