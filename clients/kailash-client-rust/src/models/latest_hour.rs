use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct LatestHour {
    #[serde(rename = "categories", skip_serializing_if = "Option::is_none")]
    pub categories: Option<Vec<models::CategoryDataVolume>>,
    #[serde(rename = "hourBucket", skip_serializing_if = "Option::is_none")]
    pub hour_bucket: Option<chrono::DateTime<chrono::FixedOffset>>,
}

impl LatestHour {
    pub fn new() -> LatestHour {
        LatestHour {
            categories: None,
            hour_bucket: None,
        }
    }
}
