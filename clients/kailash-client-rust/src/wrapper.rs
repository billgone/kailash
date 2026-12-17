// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

use crate::apis::configuration::Configuration;

pub struct KailashClient {
    pub configuration: Configuration,
    basic: Option<String>,
}

fn client_with_auth(auth_header: Option<&str>) -> reqwest::Client {
    let mut headers = reqwest::header::HeaderMap::new();
    if let Some(value) = auth_header {

        headers.insert(
            reqwest::header::AUTHORIZATION,
            reqwest::header::HeaderValue::from_str(value)
                .expect("invalid Authorization header value"),
        );
    }
    reqwest::Client::builder()
        .default_headers(headers)
        .build()
        .expect("reqwest client build")
}

impl KailashClient {
    pub fn new(base_url: &str, auth: Option<(&str, &str)>) -> Self {
        let mut configuration = Configuration {
            base_path: base_url.to_string(),
            ..Default::default()
        };
        let basic = auth.map(|(user, password)| {
            use base64::Engine;
            format!(
                "Basic {}",
                base64::engine::general_purpose::STANDARD.encode(format!("{user}:{password}"))
            )
        });
        if let Some(value) = &basic {
            configuration.client = client_with_auth(Some(value));
        }
        KailashClient { configuration, basic }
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
        let bearer = format!("Bearer {token}");
        self.configuration.client = client_with_auth(Some(&bearer));
        Ok(())
    }

    pub async fn logout(&mut self) -> Result<(), Box<dyn std::error::Error>> {
        crate::apis::auth_controller_api::logout(&self.configuration).await?;

        self.configuration.client = client_with_auth(self.basic.as_deref());
        Ok(())
    }
}
