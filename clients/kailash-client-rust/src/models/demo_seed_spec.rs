use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct DemoSeedSpec {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "entries", skip_serializing_if = "Option::is_none")]
    pub entries: Option<Vec<String>>,
}

impl DemoSeedSpec {
    pub fn new() -> DemoSeedSpec {
        DemoSeedSpec {
            category: None,
            entries: None,
        }
    }
}
