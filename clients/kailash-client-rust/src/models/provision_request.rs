use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct ProvisionRequest {
    #[serde(rename = "spec", skip_serializing_if = "Option::is_none")]
    pub spec: Option<Box<models::SeedSpec>>,
}

impl ProvisionRequest {
    pub fn new() -> ProvisionRequest {
        ProvisionRequest {
            spec: None,
        }
    }
}
