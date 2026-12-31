use super::{configuration, ContentType, Error};
use crate::{apis::ResponseContent, models};
use reqwest;
use serde::{de::Error as _, Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(untagged)]
pub enum AuditEventsError {
    UnknownValue(serde_json::Value),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(untagged)]
pub enum AuditEventsExportError {
    UnknownValue(serde_json::Value),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(untagged)]
pub enum AuditPurgeError {
    UnknownValue(serde_json::Value),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(untagged)]
pub enum AuditSlotHistoryError {
    UnknownValue(serde_json::Value),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(untagged)]
pub enum AuditStatsError {
    UnknownValue(serde_json::Value),
}

pub async fn audit_events(
    configuration: &configuration::Configuration,
    slot_id: Option<&str>,
    caller_app: Option<&str>,
    caller_run: Option<&str>,
    category: Option<&str>,
    operator: Option<&str>,
    event_type: Option<&str>,
    outcome: Option<&str>,
    trigger_source: Option<&str>,
    from: Option<chrono::DateTime<chrono::FixedOffset>>,
    to: Option<chrono::DateTime<chrono::FixedOffset>>,
    page: Option<i32>,
    size: Option<i32>,
    sort: Option<&str>,
) -> Result<models::AuditEventPage, Error<AuditEventsError>> {

    let p_query_slot_id = slot_id;
    let p_query_caller_app = caller_app;
    let p_query_caller_run = caller_run;
    let p_query_category = category;
    let p_query_operator = operator;
    let p_query_event_type = event_type;
    let p_query_outcome = outcome;
    let p_query_trigger_source = trigger_source;
    let p_query_from = from;
    let p_query_to = to;
    let p_query_page = page;
    let p_query_size = size;
    let p_query_sort = sort;

    let uri_str = format!("{}/api/audit/events", configuration.base_path);
    let mut req_builder = configuration.client.request(reqwest::Method::GET, &uri_str);

    if let Some(ref param_value) = p_query_slot_id {
        req_builder = req_builder.query(&[("slotId", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_caller_app {
        req_builder = req_builder.query(&[("callerApp", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_caller_run {
        req_builder = req_builder.query(&[("callerRun", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_category {
        req_builder = req_builder.query(&[("category", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_operator {
        req_builder = req_builder.query(&[("operator", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_event_type {
        req_builder = req_builder.query(&[("eventType", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_outcome {
        req_builder = req_builder.query(&[("outcome", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_trigger_source {
        req_builder = req_builder.query(&[("triggerSource", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_from {
        req_builder = req_builder.query(&[("from", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_to {
        req_builder = req_builder.query(&[("to", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_page {
        req_builder = req_builder.query(&[("page", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_size {
        req_builder = req_builder.query(&[("size", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_sort {
        req_builder = req_builder.query(&[("sort", &param_value.to_string())]);
    }
    if let Some(ref user_agent) = configuration.user_agent {
        req_builder = req_builder.header(reqwest::header::USER_AGENT, user_agent.clone());
    }

    let req = req_builder.build()?;
    let resp = configuration.client.execute(req).await?;

    let status = resp.status();
    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("application/octet-stream");
    let content_type = super::ContentType::from(content_type);

    if !status.is_client_error() && !status.is_server_error() {
        let content = resp.text().await?;
        match content_type {
            ContentType::Json => serde_json::from_str(&content).map_err(Error::from),
            ContentType::Text => return Err(Error::from(serde_json::Error::custom("Received `text/plain` content type response that cannot be converted to `models::AuditEventPage`"))),
            ContentType::Unsupported(unknown_type) => return Err(Error::from(serde_json::Error::custom(format!("Received `{unknown_type}` content type response that cannot be converted to `models::AuditEventPage`")))),
        }
    } else {
        let content = resp.text().await?;
        let entity: Option<AuditEventsError> = serde_json::from_str(&content).ok();
        Err(Error::ResponseError(ResponseContent {
            status,
            content,
            entity,
        }))
    }
}

pub async fn audit_events_export(
    configuration: &configuration::Configuration,
    slot_id: Option<&str>,
    caller_app: Option<&str>,
    caller_run: Option<&str>,
    category: Option<&str>,
    operator: Option<&str>,
    event_type: Option<&str>,
    outcome: Option<&str>,
    trigger_source: Option<&str>,
    from: Option<chrono::DateTime<chrono::FixedOffset>>,
    to: Option<chrono::DateTime<chrono::FixedOffset>>,
) -> Result<
    impl futures_util::Stream<Item = reqwest::Result<bytes::Bytes>>,
    Error<AuditEventsExportError>,
> {

    let p_query_slot_id = slot_id;
    let p_query_caller_app = caller_app;
    let p_query_caller_run = caller_run;
    let p_query_category = category;
    let p_query_operator = operator;
    let p_query_event_type = event_type;
    let p_query_outcome = outcome;
    let p_query_trigger_source = trigger_source;
    let p_query_from = from;
    let p_query_to = to;

    let uri_str = format!("{}/api/audit/events/export", configuration.base_path);
    let mut req_builder = configuration.client.request(reqwest::Method::GET, &uri_str);

    if let Some(ref param_value) = p_query_slot_id {
        req_builder = req_builder.query(&[("slotId", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_caller_app {
        req_builder = req_builder.query(&[("callerApp", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_caller_run {
        req_builder = req_builder.query(&[("callerRun", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_category {
        req_builder = req_builder.query(&[("category", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_operator {
        req_builder = req_builder.query(&[("operator", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_event_type {
        req_builder = req_builder.query(&[("eventType", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_outcome {
        req_builder = req_builder.query(&[("outcome", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_trigger_source {
        req_builder = req_builder.query(&[("triggerSource", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_from {
        req_builder = req_builder.query(&[("from", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_to {
        req_builder = req_builder.query(&[("to", &param_value.to_string())]);
    }
    if let Some(ref user_agent) = configuration.user_agent {
        req_builder = req_builder.header(reqwest::header::USER_AGENT, user_agent.clone());
    }

    let req = req_builder.build()?;
    let resp = configuration.client.execute(req).await?;

    let status = resp.status();

    if !status.is_client_error() && !status.is_server_error() {

        Ok(resp.bytes_stream())
    } else {
        let content = resp.text().await?;
        let entity: Option<AuditEventsExportError> = serde_json::from_str(&content).ok();
        Err(Error::ResponseError(ResponseContent {
            status,
            content,
            entity,
        }))
    }
}

pub async fn audit_purge(
    configuration: &configuration::Configuration,
    before: Option<chrono::DateTime<chrono::FixedOffset>>,
) -> Result<i64, Error<AuditPurgeError>> {

    let p_query_before = before;

    let uri_str = format!("{}/api/audit/events", configuration.base_path);
    let mut req_builder = configuration
        .client
        .request(reqwest::Method::DELETE, &uri_str);

    if let Some(ref param_value) = p_query_before {
        req_builder = req_builder.query(&[("before", &param_value.to_string())]);
    }
    if let Some(ref user_agent) = configuration.user_agent {
        req_builder = req_builder.header(reqwest::header::USER_AGENT, user_agent.clone());
    }

    let req = req_builder.build()?;
    let resp = configuration.client.execute(req).await?;

    let status = resp.status();
    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("application/octet-stream");
    let content_type = super::ContentType::from(content_type);

    if !status.is_client_error() && !status.is_server_error() {
        let content = resp.text().await?;
        match content_type {
            ContentType::Json => serde_json::from_str(&content).map_err(Error::from),
            ContentType::Text => return Err(Error::from(serde_json::Error::custom("Received `text/plain` content type response that cannot be converted to `i64`"))),
            ContentType::Unsupported(unknown_type) => return Err(Error::from(serde_json::Error::custom(format!("Received `{unknown_type}` content type response that cannot be converted to `i64`")))),
        }
    } else {
        let content = resp.text().await?;
        let entity: Option<AuditPurgeError> = serde_json::from_str(&content).ok();
        Err(Error::ResponseError(ResponseContent {
            status,
            content,
            entity,
        }))
    }
}

pub async fn audit_slot_history(
    configuration: &configuration::Configuration,
    slot_id: &str,
) -> Result<Vec<models::AuditEventView>, Error<AuditSlotHistoryError>> {

    let p_path_slot_id = slot_id;

    let uri_str = format!(
        "{}/api/slots/{slotId}/history",
        configuration.base_path,
        slotId = crate::apis::urlencode(p_path_slot_id)
    );
    let mut req_builder = configuration.client.request(reqwest::Method::GET, &uri_str);

    if let Some(ref user_agent) = configuration.user_agent {
        req_builder = req_builder.header(reqwest::header::USER_AGENT, user_agent.clone());
    }

    let req = req_builder.build()?;
    let resp = configuration.client.execute(req).await?;

    let status = resp.status();
    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("application/octet-stream");
    let content_type = super::ContentType::from(content_type);

    if !status.is_client_error() && !status.is_server_error() {
        let content = resp.text().await?;
        match content_type {
            ContentType::Json => serde_json::from_str(&content).map_err(Error::from),
            ContentType::Text => return Err(Error::from(serde_json::Error::custom("Received `text/plain` content type response that cannot be converted to `Vec&lt;models::AuditEventView&gt;`"))),
            ContentType::Unsupported(unknown_type) => return Err(Error::from(serde_json::Error::custom(format!("Received `{unknown_type}` content type response that cannot be converted to `Vec&lt;models::AuditEventView&gt;`")))),
        }
    } else {
        let content = resp.text().await?;
        let entity: Option<AuditSlotHistoryError> = serde_json::from_str(&content).ok();
        Err(Error::ResponseError(ResponseContent {
            status,
            content,
            entity,
        }))
    }
}

pub async fn audit_stats(
    configuration: &configuration::Configuration,
    group_by: Option<&str>,
    from: Option<chrono::DateTime<chrono::FixedOffset>>,
    to: Option<chrono::DateTime<chrono::FixedOffset>>,
    granularity: Option<&str>,
) -> Result<models::AuditStatsResult, Error<AuditStatsError>> {

    let p_query_group_by = group_by;
    let p_query_from = from;
    let p_query_to = to;
    let p_query_granularity = granularity;

    let uri_str = format!("{}/api/audit/stats", configuration.base_path);
    let mut req_builder = configuration.client.request(reqwest::Method::GET, &uri_str);

    if let Some(ref param_value) = p_query_group_by {
        req_builder = req_builder.query(&[("groupBy", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_from {
        req_builder = req_builder.query(&[("from", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_to {
        req_builder = req_builder.query(&[("to", &param_value.to_string())]);
    }
    if let Some(ref param_value) = p_query_granularity {
        req_builder = req_builder.query(&[("granularity", &param_value.to_string())]);
    }
    if let Some(ref user_agent) = configuration.user_agent {
        req_builder = req_builder.header(reqwest::header::USER_AGENT, user_agent.clone());
    }

    let req = req_builder.build()?;
    let resp = configuration.client.execute(req).await?;

    let status = resp.status();
    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("application/octet-stream");
    let content_type = super::ContentType::from(content_type);

    if !status.is_client_error() && !status.is_server_error() {
        let content = resp.text().await?;
        match content_type {
            ContentType::Json => serde_json::from_str(&content).map_err(Error::from),
            ContentType::Text => return Err(Error::from(serde_json::Error::custom("Received `text/plain` content type response that cannot be converted to `models::AuditStatsResult`"))),
            ContentType::Unsupported(unknown_type) => return Err(Error::from(serde_json::Error::custom(format!("Received `{unknown_type}` content type response that cannot be converted to `models::AuditStatsResult`")))),
        }
    } else {
        let content = resp.text().await?;
        let entity: Option<AuditStatsError> = serde_json::from_str(&content).ok();
        Err(Error::ResponseError(ResponseContent {
            status,
            content,
            entity,
        }))
    }
}
