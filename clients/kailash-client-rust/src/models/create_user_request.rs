use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct CreateUserRequest {
    #[serde(rename = "agentPool", skip_serializing_if = "Option::is_none")]
    pub agent_pool: Option<String>,
    #[serde(rename = "nickName")]
    pub nick_name: String,
    #[serde(rename = "password")]
    pub password: String,
    #[serde(rename = "role")]
    pub role: String,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
    #[serde(rename = "username")]
    pub username: String,
}

impl CreateUserRequest {
    pub fn new(
        nick_name: String,
        password: String,
        role: String,
        username: String,
    ) -> CreateUserRequest {
        CreateUserRequest {
            agent_pool: None,
            nick_name,
            password,
            role,
            tenant_id: None,
            username,
        }
    }
}
