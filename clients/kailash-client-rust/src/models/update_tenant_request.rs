use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct UpdateTenantRequest {
    #[serde(rename = "providerFallback")]
    pub provider_fallback: bool,
    #[serde(rename = "providerSlotQuota", skip_serializing_if = "Option::is_none")]
    pub provider_slot_quota: Option<i32>,
    #[serde(rename = "sitePriority", skip_serializing_if = "Option::is_none")]
    pub site_priority: Option<Vec<String>>,
}

impl UpdateTenantRequest {
    pub fn new(provider_fallback: bool) -> UpdateTenantRequest {
        UpdateTenantRequest {
            provider_fallback,
            provider_slot_quota: None,
            site_priority: None,
        }
    }
}
