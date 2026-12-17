use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct ChangeOwnPasswordRequest {
    #[serde(rename = "newPassword")]
    pub new_password: String,
    #[serde(rename = "oldPassword")]
    pub old_password: String,
}

impl ChangeOwnPasswordRequest {
    pub fn new(new_password: String, old_password: String) -> ChangeOwnPasswordRequest {
        ChangeOwnPasswordRequest {
            new_password,
            old_password,
        }
    }
}
