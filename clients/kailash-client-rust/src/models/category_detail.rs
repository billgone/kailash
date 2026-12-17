use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct CategoryDetail {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "description", skip_serializing_if = "Option::is_none")]
    pub description: Option<String>,
    #[serde(rename = "enabled", skip_serializing_if = "Option::is_none")]
    pub enabled: Option<bool>,
    #[serde(rename = "gaugeFields", skip_serializing_if = "Option::is_none")]
    pub gauge_fields: Option<Vec<models::GaugeFieldDoc>>,
    #[serde(rename = "healthyCount", skip_serializing_if = "Option::is_none")]
    pub healthy_count: Option<i32>,
    #[serde(rename = "instanceCount", skip_serializing_if = "Option::is_none")]
    pub instance_count: Option<i32>,
    #[serde(rename = "sdkVersion", skip_serializing_if = "Option::is_none")]
    pub sdk_version: Option<String>,
    #[serde(rename = "seedFields", skip_serializing_if = "Option::is_none")]
    pub seed_fields: Option<Vec<models::SpecFieldDoc>>,
    #[serde(rename = "specFields", skip_serializing_if = "Option::is_none")]
    pub spec_fields: Option<Vec<models::SpecFieldDoc>>,
    #[serde(rename = "specType", skip_serializing_if = "Option::is_none")]
    pub spec_type: Option<String>,
    #[serde(rename = "supportedVersions", skip_serializing_if = "Option::is_none")]
    pub supported_versions: Option<Vec<String>>,
    #[serde(rename = "totalCapacity", skip_serializing_if = "Option::is_none")]
    pub total_capacity: Option<i32>,
    #[serde(rename = "totalUsed", skip_serializing_if = "Option::is_none")]
    pub total_used: Option<i64>,
    #[serde(rename = "usage", skip_serializing_if = "Option::is_none")]
    pub usage: Option<String>,
}

impl CategoryDetail {
    pub fn new() -> CategoryDetail {
        CategoryDetail {
            category: None,
            description: None,
            enabled: None,
            gauge_fields: None,
            healthy_count: None,
            instance_count: None,
            sdk_version: None,
            seed_fields: None,
            spec_fields: None,
            spec_type: None,
            supported_versions: None,
            total_capacity: None,
            total_used: None,
            usage: None,
        }
    }
}
