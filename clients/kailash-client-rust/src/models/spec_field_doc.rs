use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct SpecFieldDoc {
    #[serde(rename = "description", skip_serializing_if = "Option::is_none")]
    pub description: Option<String>,
    #[serde(rename = "jsonType", skip_serializing_if = "Option::is_none")]
    pub json_type: Option<String>,
    #[serde(rename = "name", skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(rename = "required", skip_serializing_if = "Option::is_none")]
    pub required: Option<bool>,
}

impl SpecFieldDoc {
    pub fn new() -> SpecFieldDoc {
        SpecFieldDoc {
            description: None,
            json_type: None,
            name: None,
            required: None,
        }
    }
}
