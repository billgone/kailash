use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct GaugeFieldDoc {
    #[serde(rename = "description", skip_serializing_if = "Option::is_none")]
    pub description: Option<String>,
    #[serde(rename = "name", skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
}

impl GaugeFieldDoc {
    pub fn new() -> GaugeFieldDoc {
        GaugeFieldDoc {
            description: None,
            name: None,
        }
    }
}
