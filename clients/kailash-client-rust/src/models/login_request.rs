use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct LoginRequest {
    #[serde(rename = "password")]
    pub password: String,
    #[serde(rename = "username")]
    pub username: String,
}

impl LoginRequest {
    pub fn new(password: String, username: String) -> LoginRequest {
        LoginRequest {
            password,
            username,
        }
    }
}
