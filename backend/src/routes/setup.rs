use crate::{
    auth, db,
    error::ApiError,
    state::AppState,
    util::{json_response, sha256_hex},
};
use axum::{extract::State, http::StatusCode, response::Response, Json};
use serde::Deserialize;
use serde_json::{json, Value};
use std::sync::Arc;

#[derive(Deserialize)]
pub struct SetupRequest {
    pub instance_name: String,
    pub username: String,
    pub password: String,
    /// Required only when `NIMBO_SETUP_TOKEN` is configured.
    #[serde(default)]
    pub setup_token: Option<String>,
}

async fn setup_complete(state: &AppState) -> Result<bool, ApiError> {
    Ok(db::get_setting(&state.pool, "setup_complete")
        .await?
        .map(|value| value == "true")
        .unwrap_or(false))
}

async fn instance_name(state: &AppState) -> Result<String, ApiError> {
    Ok(db::get_setting(&state.pool, "instance_name")
        .await?
        .unwrap_or_else(|| "Nimbo".into()))
}

pub async fn status(State(state): State<Arc<AppState>>) -> Result<Json<Value>, ApiError> {
    Ok(Json(json!({
        "setup_complete": setup_complete(&state).await?,
        "instance_name": instance_name(&state).await?,
        "setup_token_required": state.setup_token_required,
    })))
}

fn verify_setup_token(state: &AppState, supplied: Option<&str>) -> Result<(), ApiError> {
    let configured = state
        .setup_token
        .lock()
        .map_err(|_| ApiError::internal("setup state unavailable"))?
        .clone();
    check_setup_token(configured.as_deref(), supplied)
}

/// `expected` is the SHA-256 hex of the configured bootstrap token (state never
/// retains the plaintext). Comparison is hashed on both sides in constant time.
fn check_setup_token(expected_hash: Option<&str>, supplied: Option<&str>) -> Result<(), ApiError> {
    let Some(expected) = expected_hash else {
        return Ok(());
    };
    let supplied_hash = sha256_hex(supplied.unwrap_or("").as_bytes());
    if !auth::constant_time_eq(&supplied_hash, expected) {
        return Err(ApiError::new(
            StatusCode::UNAUTHORIZED,
            "a valid setup token is required",
        ));
    }
    Ok(())
}

pub async fn complete_setup(
    State(state): State<Arc<AppState>>,
    Json(req): Json<SetupRequest>,
) -> Result<Response, ApiError> {
    // Authenticate the bootstrap path before any validation or expensive work.
    verify_setup_token(&state, req.setup_token.as_deref())?;

    let instance_name = req.instance_name.trim().to_string();
    let username = req.username.trim().to_string();

    if instance_name.is_empty() || instance_name.chars().count() > 64 {
        return Err(ApiError::bad_request(
            "instance name must be between 1 and 64 characters",
        ));
    }
    if instance_name.chars().any(char::is_control) {
        return Err(ApiError::bad_request(
            "instance name contains control characters",
        ));
    }
    if !(3..=32).contains(&username.chars().count()) || username.len() > 64 {
        return Err(ApiError::bad_request(
            "username must be between 3 and 32 characters",
        ));
    }
    if !username
        .chars()
        .all(|c| c.is_alphanumeric() || c == '_' || c == '-' || c == '.')
    {
        return Err(ApiError::bad_request(
            "username may contain letters, numbers, dots, dashes and underscores",
        ));
    }
    auth::validate_password(&req.password)?;

    // Cheap rejection before expensive Argon2 hashing; the transaction below
    // still rechecks so concurrent requests cannot both win.
    if setup_complete(&state).await? {
        return Err(ApiError::conflict("instance is already set up"));
    }

    let password_hash = auth::hash_password_bounded(&state, &req.password).await?;
    let user_id = uuid::Uuid::new_v4().to_string();
    let now = crate::now();

    let mut tx = state.pool.begin().await?;

    let existing: Option<(String,)> =
        sqlx::query_as("SELECT value FROM settings WHERE key = 'setup_complete'")
            .fetch_optional(&mut *tx)
            .await?;
    if existing.map(|row| row.0 == "true").unwrap_or(false) {
        return Err(ApiError::conflict("instance is already set up"));
    }

    sqlx::query(
        "INSERT INTO users (id, username, password_hash, role, created_at) \
         VALUES (?, ?, ?, 'admin', ?)",
    )
    .bind(&user_id)
    .bind(&username)
    .bind(&password_hash)
    .bind(now)
    .execute(&mut *tx)
    .await?;

    sqlx::query("UPDATE settings SET value = 'true' WHERE key = 'setup_complete'")
        .execute(&mut *tx)
        .await?;
    sqlx::query("UPDATE settings SET value = ? WHERE key = 'instance_name'")
        .bind(&instance_name)
        .execute(&mut *tx)
        .await?;

    tx.commit().await?;

    // The bootstrap verifier has served its purpose; drop it from memory for
    // the rest of the process lifetime. (The deployment environment variable,
    // if one was used, remains visible to the process environment — operators
    // should remove it from the compose file after first run; a restart with
    // setup already complete never loads it back into state.)
    if let Ok(mut guard) = state.setup_token.lock() {
        guard.take();
    }

    let token = auth::create_session(&state.pool, &user_id, state.cfg.session_ttl_secs).await?;
    let cookie = auth::session_cookie(&token, state.cfg.session_ttl_secs, state.cfg.secure_cookies);

    Ok(json_response(
        StatusCode::CREATED,
        json!({
            "instance_name": instance_name,
            "user": { "id": user_id, "username": username, "role": "admin" }
        }),
        Some(cookie),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn setup_token_is_optional_when_unconfigured() {
        assert!(check_setup_token(None, None).is_ok());
        assert!(check_setup_token(None, Some("anything")).is_ok());
    }

    #[test]
    fn configured_setup_token_fails_closed() {
        // State stores only the SHA-256 verifier of the bootstrap token.
        let token = "0123456789abcdef";
        let expected_hash = sha256_hex(token.as_bytes());
        let expected = Some(expected_hash.as_str());
        assert!(check_setup_token(expected, Some(token)).is_ok());
        assert!(check_setup_token(expected, Some("0123456789abcdee")).is_err());
        assert!(check_setup_token(expected, None).is_err());
        assert!(check_setup_token(expected, Some("")).is_err());
        // A plaintext token must not verify against its own hash position.
        assert!(check_setup_token(Some(token), Some(token)).is_err());
    }
}
