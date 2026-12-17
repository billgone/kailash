use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct CreateTenantRequest {
    #[serde(rename = "providerFallback")]
    pub provider_fallback: bool,
    #[serde(rename = "providerSlotQuota", skip_serializing_if = "Option::is_none")]
    pub provider_slot_quota: Option<i32>,
    #[serde(rename = "sitePriority", skip_serializing_if = "Option::is_none")]
    pub site_priority: Option<Vec<String>>,
    #[serde(rename = "tenantId")]
    pub tenant_id: String,
}

impl CreateTenantRequest {
    pub fn new(provider_fallback: bool, tenant_id: String) -> CreateTenantRequest {
        CreateTenantRequest {
            provider_fallback,
            provider_slot_quota: None,
            site_priority: None,
            tenant_id,
        }
    }
}
