use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct MinioSeedSpec {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "entries", skip_serializing_if = "Option::is_none")]
    pub entries: Option<Vec<models::Entry>>,
}

impl MinioSeedSpec {
    pub fn new() -> MinioSeedSpec {
        MinioSeedSpec {
            category: None,
            entries: None,
        }
    }
}
