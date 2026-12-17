use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct PagedModelSlotView {
    #[serde(rename = "content", skip_serializing_if = "Option::is_none")]
    pub content: Option<Vec<models::SlotView>>,
    #[serde(rename = "page", skip_serializing_if = "Option::is_none")]
    pub page: Option<Box<models::PageMetadata>>,
}

impl PagedModelSlotView {
    pub fn new() -> PagedModelSlotView {
        PagedModelSlotView {
            content: None,
            page: None,
        }
    }
}
