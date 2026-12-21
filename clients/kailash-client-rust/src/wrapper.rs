// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

use std::time::Duration;

use crate::apis::configuration::Configuration;
use crate::Credentials;

pub struct KailashClient {
    pub configuration: Configuration,
    timeout: Option<Duration>,
}

fn client_with_auth(
    auth_header: Option<&str>,
    timeout: Option<Duration>,
) -> Result<reqwest::Client, Box<dyn std::error::Error>> {
    let mut headers = reqwest::header::HeaderMap::new();
    if let Some(value) = auth_header {

        headers.insert(
            reqwest::header::AUTHORIZATION,
            reqwest::header::HeaderValue::from_str(value)?,
        );
    }
    let mut client = reqwest::Client::builder().default_headers(headers);
    if let Some(timeout) = timeout {
        client = client.timeout(timeout);
    }
    Ok(client.build()?)
}

pub struct KailashClientBuilder {
    base_url: String,
    credentials: Credentials,
    timeout: Option<Duration>,
}

impl KailashClientBuilder {
        pub fn timeout(mut self, d: Duration) -> Self {
        self.timeout = Some(d);
        self
    }

        pub async fn build(self) -> Result<KailashClient, Box<dyn std::error::Error>> {
        let configuration = Configuration {
            base_path: self.base_url,
            client: client_with_auth(None, self.timeout)?,
            ..Default::default()
        };
        let mut client = KailashClient {
            configuration,
            timeout: self.timeout,
        };

        match self.credentials {
            Credentials::Password { username, password } => {
                client.login(&username, &password).await?;
            }
            Credentials::Token(token) => {

                if token.trim().is_empty() {
                    return Err("kailash token is required (empty and blank are rejected)".into());
                }
                let bearer = format!("Bearer {token}");
                client.configuration.client = client_with_auth(Some(&bearer), self.timeout)?;
            }
            Credentials::None => {}
        }
        Ok(client)
    }
}

impl KailashClient {
        pub fn builder(base_url: &str, credentials: Credentials) -> KailashClientBuilder {
        KailashClientBuilder {
            base_url: base_url.to_string(),
            credentials,
            timeout: None,
        }
    }

    pub async fn login(
        &mut self,
        username: &str,
        password: &str,
    ) -> Result<(), Box<dyn std::error::Error>> {
        let request = crate::models::LoginRequest {
            username: username.to_string(),
            password: password.to_string(),
        };
        let result = crate::apis::auth_controller_api::login(&self.configuration, request).await?;
        let token = result.token.ok_or("login response missing token")?;

        if token.trim().is_empty() {
            return Err("login response token is empty or blank".into());
        }
        let bearer = format!("Bearer {token}");
        self.configuration.client = client_with_auth(Some(&bearer), self.timeout)?;
        Ok(())
    }

    pub async fn logout(&mut self) -> Result<(), Box<dyn std::error::Error>> {
        let result = crate::apis::auth_controller_api::logout(&self.configuration).await;

        self.configuration.client = client_with_auth(None, self.timeout)?;
        result.map_err(Into::into)
    }
}
