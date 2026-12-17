use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct ChangePasswordRequest {
    #[serde(rename = "newPassword")]
    pub new_password: String,
}

impl ChangePasswordRequest {
    pub fn new(new_password: String) -> ChangePasswordRequest {
        ChangePasswordRequest {
            new_password,
        }
    }
}
