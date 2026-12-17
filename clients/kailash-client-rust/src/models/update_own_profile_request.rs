use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct UpdateOwnProfileRequest {
    #[serde(rename = "nickName", skip_serializing_if = "Option::is_none")]
    pub nick_name: Option<String>,
    #[serde(rename = "username", skip_serializing_if = "Option::is_none")]
    pub username: Option<String>,
}

impl UpdateOwnProfileRequest {
    pub fn new() -> UpdateOwnProfileRequest {
        UpdateOwnProfileRequest {
            nick_name: None,
            username: None,
        }
    }
}
