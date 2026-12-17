use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct CategoryInfo {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "enabled", skip_serializing_if = "Option::is_none")]
    pub enabled: Option<bool>,
    #[serde(rename = "healthyCount", skip_serializing_if = "Option::is_none")]
    pub healthy_count: Option<i32>,
    #[serde(rename = "instanceCount", skip_serializing_if = "Option::is_none")]
    pub instance_count: Option<i32>,
    #[serde(rename = "sdkVersion", skip_serializing_if = "Option::is_none")]
    pub sdk_version: Option<String>,
    #[serde(rename = "specType", skip_serializing_if = "Option::is_none")]
    pub spec_type: Option<String>,
    #[serde(rename = "supportedVersions", skip_serializing_if = "Option::is_none")]
    pub supported_versions: Option<Vec<String>>,
    #[serde(rename = "totalCapacity", skip_serializing_if = "Option::is_none")]
    pub total_capacity: Option<i32>,
    #[serde(rename = "totalUsed", skip_serializing_if = "Option::is_none")]
    pub total_used: Option<i64>,
}

impl CategoryInfo {
    pub fn new() -> CategoryInfo {
        CategoryInfo {
            category: None,
            enabled: None,
            healthy_count: None,
            instance_count: None,
            sdk_version: None,
            spec_type: None,
            supported_versions: None,
            total_capacity: None,
            total_used: None,
        }
    }
}
