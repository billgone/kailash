use crate::models;
use serde::{Deserialize, Serialize};

use serde_with::serde_as;

#[serde_as]
#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct Entry {
    #[serde_as(as = "Option<serde_with::base64::Base64>")]
    #[serde(rename = "content", skip_serializing_if = "Option::is_none")]
    pub content: Option<Vec<u8>>,
    #[serde(rename = "contentType", skip_serializing_if = "Option::is_none")]
    pub content_type: Option<String>,
    #[serde(rename = "objectKey", skip_serializing_if = "Option::is_none")]
    pub object_key: Option<String>,
}

impl Entry {
        pub fn new() -> Entry {
        Entry {
            content: None,
            content_type: None,
            object_key: None,
        }
    }
}
