use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct RedisSeedSpec {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "entries", skip_serializing_if = "Option::is_none")]
    pub entries: Option<Vec<models::SeedEntry>>,
}

impl RedisSeedSpec {
    pub fn new() -> RedisSeedSpec {
        RedisSeedSpec {
            category: None,
            entries: None,
        }
    }
}
