//! Idempotent creates and media uploads for API v2 (`Idempotency-Key` request header).
//!
//! A client may resend one after a lost response. When the request carries a key, the key is
//! stored with the new resource in the same transaction; a repeat with the same user, kind and key
//! returns the existing resource (same status and body shape as the original create).

use axum::{
    Json,
    http::{HeaderMap, StatusCode},
    response::{IntoResponse, Response},
};
use chrono::{Duration, SecondsFormat, Utc};
use sqlx::{SqliteConnection, SqlitePool};

pub(crate) const HEADER: &str = "idempotency-key";
const MAX_KEY_LEN: usize = 128;
/// Keys older than this are forgotten.
const RETENTION_DAYS: i64 = 7;

/// A validated key: 1-128 characters of `[A-Za-z0-9_-]`.
#[derive(Clone, Debug, PartialEq, Eq)]
pub(crate) struct IdempotencyKey(String);

impl IdempotencyKey {
    pub(crate) fn parse(value: &str) -> Option<Self> {
        let valid = (1..=MAX_KEY_LEN).contains(&value.len())
            && value
                .bytes()
                .all(|byte| byte.is_ascii_alphanumeric() || byte == b'_' || byte == b'-');
        valid.then(|| Self(value.to_owned()))
    }

    pub(crate) fn as_str(&self) -> &str {
        &self.0
    }
}

/// The header is absent (`Ok(None)`) or valid; a malformed value is `Err(())`.
#[allow(clippy::result_unit_err)]
pub(crate) fn from_headers(headers: &HeaderMap) -> Result<Option<IdempotencyKey>, ()> {
    let mut values = headers.get_all(HEADER).iter();
    let Some(first) = values.next() else {
        return Ok(None);
    };
    if values.next().is_some() {
        return Err(());
    }
    first
        .to_str()
        .ok()
        .and_then(IdempotencyKey::parse)
        .map(Some)
        .ok_or(())
}

fn error_response(status: StatusCode, code: &'static str, message: &'static str) -> Response {
    (
        status,
        Json(serde_json::json!({"error": {"code": code, "message": message}})),
    )
        .into_response()
}

/// `400 invalid_idempotency_key`.
pub(crate) fn invalid_key_response() -> Response {
    error_response(
        StatusCode::BAD_REQUEST,
        "invalid_idempotency_key",
        "Idempotency-Key must be 1-128 characters of A-Z, a-z, 0-9, _ or -",
    )
}

/// `409 idempotency_key_reused`: the key's resource was deleted or trashed since.
pub(crate) fn key_reused_response() -> Response {
    error_response(
        StatusCode::CONFLICT,
        "idempotency_key_reused",
        "This Idempotency-Key already created a resource that no longer exists",
    )
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Kind {
    Project,
    Yarn,
    /// An uploaded image, attachment or yarn photo; the resource is a `media_files` row.
    Media,
}

impl Kind {
    fn as_str(self) -> &'static str {
        match self {
            Self::Project => "project",
            Self::Yarn => "yarn",
            Self::Media => "media",
        }
    }
}

/// The resource id a previous create with this key produced, if any.
pub(crate) async fn lookup(
    conn: &mut SqliteConnection,
    user_id: i64,
    kind: Kind,
    key: &IdempotencyKey,
) -> Result<Option<i64>, sqlx::Error> {
    sqlx::query_scalar::<_, i64>(
        "SELECT resource_id FROM idempotency_keys WHERE user_id = ? AND kind = ? AND key = ?",
    )
    .bind(user_id)
    .bind(kind.as_str())
    .bind(key.as_str())
    .fetch_optional(conn)
    .await
}

/// Remember the key for the resource just created; call inside the creating transaction.
pub(crate) async fn record(
    conn: &mut SqliteConnection,
    user_id: i64,
    kind: Kind,
    key: &IdempotencyKey,
    resource_id: i64,
) -> Result<(), sqlx::Error> {
    sqlx::query(
        "INSERT INTO idempotency_keys (user_id, kind, key, resource_id, created_at) \
         VALUES (?, ?, ?, ?, ?)",
    )
    .bind(user_id)
    .bind(kind.as_str())
    .bind(key.as_str())
    .bind(resource_id)
    .bind(Utc::now().to_rfc3339_opts(SecondsFormat::Micros, true))
    .execute(conn)
    .await?;
    Ok(())
}

/// Delete keys older than the retention period; returns the number of rows removed. The server
/// binary should call this periodically (for example hourly).
pub async fn purge_expired_idempotency_keys(pool: &SqlitePool) -> Result<u64, sqlx::Error> {
    let cutoff =
        (Utc::now() - Duration::days(RETENTION_DAYS)).to_rfc3339_opts(SecondsFormat::Micros, true);
    let result = sqlx::query("DELETE FROM idempotency_keys WHERE created_at < ?")
        .bind(cutoff)
        .execute(pool)
        .await?;
    Ok(result.rows_affected())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn key_validation() {
        assert!(IdempotencyKey::parse("abc-DEF_123").is_some());
        assert!(IdempotencyKey::parse(&"a".repeat(128)).is_some());
        assert!(IdempotencyKey::parse(&"a".repeat(129)).is_none());
        assert!(IdempotencyKey::parse("").is_none());
        assert!(IdempotencyKey::parse("has space").is_none());
        assert!(IdempotencyKey::parse("slash/").is_none());
    }
}
