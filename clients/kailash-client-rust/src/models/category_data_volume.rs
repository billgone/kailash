use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct CategoryDataVolume {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "docCountLastSum", skip_serializing_if = "Option::is_none")]
    pub doc_count_last_sum: Option<i64>,
}

impl CategoryDataVolume {
    pub fn new() -> CategoryDataVolume {
        CategoryDataVolume {
            category: None,
            doc_count_last_sum: None,
        }
    }
}
