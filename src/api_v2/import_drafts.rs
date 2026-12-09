//! Imports that run on the server and wait for review (`import_drafts`): start one, close the
//! app, review it days later on any device. `POST` starts the same pipeline as
//! `POST /imports/preview` in the background and answers at once; `GET` lists and reads them,
//! `DELETE` dismisses one (also after the editor saved it). The push loop announces finished ones
//! (`crate::import_drafts`).

use axum::{
    Json, Router,
    body::{Body, to_bytes},
    extract::{DefaultBodyLimit, Path, State},
    http::{HeaderMap, Request, StatusCode},
    response::{IntoResponse, Response},
    routing::get,
};
use serde::{Deserialize, Serialize};
use serde_json::value::RawValue;
use sqlx::Row;
use tokio::task::JoinHandle;

use super::{
    ApiV2State, Envelope,
    access::{resource_mutation_user, resource_user},
    imports::{
        PreviewRequest, api_error, build_preview, payload_too_large, rate_limited, validation_error,
    },
};

/// Imports one user may run at the same time.
const MAX_RUNNING: i64 = 3;
/// An import that runs longer is stopped and stored as failed
/// ([`crate::import_drafts::IMPORT_TIMEOUT`]).
const IMPORT_TIMEOUT: std::time::Duration = crate::import_drafts::IMPORT_TIMEOUT;
/// Drafts one user may keep waiting.
const MAX_STORED: i64 = 50;
const MAX_REQUEST_BYTES: usize = crate::import_service::MAX_UPLOAD_BYTES + 64 * 1024;
/// An error answer of the pipeline is stored up to this size.
const MAX_ERROR_BYTES: usize = 16 * 1024;

pub(super) fn router() -> Router<ApiV2State> {
    Router::new()
        .route(
            "/imports/drafts",
            get(list)
                .post(create)
                .layer(DefaultBodyLimit::max(MAX_REQUEST_BYTES)),
        )
        .route("/imports/drafts/{id}", get(show).delete(dismiss))
}

#[derive(Deserialize, Default)]
struct DraftOptions {
    /// The language of the "ready" notification (`en`, `de`).
    #[serde(default)]
    locale: Option<String>,
}

/// A draft as the cards and the editor see it. `preview` (the preview endpoint's `data`) only
/// comes with `GET /imports/drafts/{id}`; `error` is the preview endpoint's error body.
#[derive(Serialize)]
struct DraftDto {
    id: i64,
    target: String,
    source_kind: String,
    source_url: Option<String>,
    use_ai: bool,
    status: String,
    title: Option<String>,
    image_url: Option<String>,
    created_at: i64,
    finished_at: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    error_status: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    error: Option<Box<RawValue>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    preview: Option<Box<RawValue>>,
}

/// The columns of [DraftDto] (a macro, so the queries stay static strings).
macro_rules! columns {
    () => {
        "id, target, source_kind, source_url, use_ai, status, title, image_url, created_at, \
         finished_at, error_status, error_json"
    };
}

fn dto(row: &sqlx::sqlite::SqliteRow, preview: Option<String>) -> DraftDto {
    let raw = |text: Option<String>| text.and_then(|text| RawValue::from_string(text).ok());
    DraftDto {
        id: row.get("id"),
        target: row.get("target"),
        source_kind: row.get("source_kind"),
        source_url: row.get("source_url"),
        use_ai: row.get::<i64, _>("use_ai") != 0,
        status: row.get("status"),
        title: row.get("title"),
        image_url: row.get("image_url"),
        created_at: row.get("created_at"),
        finished_at: row.get("finished_at"),
        error_status: row.get("error_status"),
        error: raw(row.get("error_json")),
        preview: raw(preview),
    }
}

fn database_error() -> Response {
    api_error(
        StatusCode::INTERNAL_SERVER_ERROR,
        "database_error",
        "The import could not be stored",
    )
}

fn not_found() -> Response {
    api_error(StatusCode::NOT_FOUND, "not_found", "Import not found")
}

async fn create(State(state): State<ApiV2State>, request: Request<Body>) -> Response {
    let user_id = match resource_mutation_user(&state.app, request.headers()).await {
        Ok(user_id) => user_id,
        Err(response) => return *response,
    };
    let Some(imports) = state.imports.clone() else {
        return api_error(
            StatusCode::SERVICE_UNAVAILABLE,
            "import_unavailable",
            "Document import is unavailable",
        );
    };
    let bytes = match to_bytes(request.into_body(), MAX_REQUEST_BYTES).await {
        Ok(bytes) => bytes,
        Err(_) => return payload_too_large(),
    };
    let Ok(preview_request) = serde_json::from_slice::<PreviewRequest>(&bytes) else {
        return validation_error("Request JSON is invalid", "body");
    };
    let options = serde_json::from_slice::<DraftOptions>(&bytes).unwrap_or_default();
    let locale = match options.locale.as_deref() {
        Some("de") => "de",
        _ => "en",
    };
    // Checked here as well, so a request that can never work is not stored as a draft.
    let (target, source_kind, source_url, use_ai) = match &preview_request {
        PreviewRequest::Url {
            url,
            use_ai,
            target,
        } => {
            if !state.app.external_imports {
                return api_error(
                    StatusCode::SERVICE_UNAVAILABLE,
                    "feature_disabled",
                    "Remote URL imports are disabled",
                );
            }
            if url.trim().is_empty() || url.len() > 2048 {
                return validation_error("URL is required and must be at most 2048 bytes", "url");
            }
            let target = match target {
                crate::url_import::ImportTarget::Yarn => "yarn",
                crate::url_import::ImportTarget::Project => "project",
            };
            (target, "url", Some(url.trim().to_owned()), *use_ai)
        }
        PreviewRequest::Text { text, use_ai } => {
            if text.trim().is_empty() {
                return validation_error("Text is required", "text");
            }
            ("project", "text", None, *use_ai)
        }
    };
    // Cheap pre-check for the common case; the insert below enforces the limits atomically.
    if let Err(response) = check_limits(&state.app.pool, user_id).await {
        return *response;
    }
    if let Err(retry_after) = state.import_preview_limiter.reserve(user_id) {
        return rate_limited(retry_after);
    }
    let now = chrono::Utc::now().timestamp();
    let inserted = insert_running(
        &state.app.pool,
        user_id,
        NewDraft {
            target,
            source_kind,
            source_url: source_url.as_deref(),
            use_ai,
            locale,
        },
        now,
    )
    .await;
    let row = match inserted {
        Ok(Some(row)) => row,
        Ok(None) => {
            // Another request took the last slot between the check and the insert.
            return match check_limits(&state.app.pool, user_id).await {
                Err(response) => *response,
                Ok(()) => api_error(
                    StatusCode::TOO_MANY_REQUESTS,
                    "too_many_imports",
                    "Wait until one of your imports is done",
                ),
            };
        }
        Err(_) => return database_error(),
    };
    let id: i64 = row.get("id");
    let job_state = state.clone();
    tokio::spawn(async move {
        run(job_state, imports, user_id, id, preview_request).await;
    });
    (
        StatusCode::ACCEPTED,
        Json(Envelope {
            data: dto(&row, None),
        }),
    )
        .into_response()
}

struct NewDraft<'a> {
    target: &'a str,
    source_kind: &'a str,
    source_url: Option<&'a str>,
    use_ai: bool,
    locale: &'a str,
}

/// Why a user may not start another import, if so.
async fn check_limits(pool: &sqlx::SqlitePool, user_id: i64) -> Result<(), Box<Response>> {
    let counts = sqlx::query(
        "SELECT COUNT(*) AS stored, COALESCE(SUM(status = 'running'), 0) AS running \
         FROM import_drafts WHERE user_id = ?",
    )
    .bind(user_id)
    .fetch_one(pool)
    .await
    .map_err(|_| Box::new(database_error()))?;
    if counts.get::<i64, _>("running") >= MAX_RUNNING {
        return Err(Box::new(api_error(
            StatusCode::TOO_MANY_REQUESTS,
            "too_many_imports",
            "Wait until one of your imports is done",
        )));
    }
    if counts.get::<i64, _>("stored") >= MAX_STORED {
        return Err(Box::new(api_error(
            StatusCode::CONFLICT,
            "too_many_drafts",
            "Review or dismiss some waiting imports first",
        )));
    }
    Ok(())
}

/// Insert a running draft only while the user is under both limits. The count and the insert are
/// one statement, so concurrent requests cannot both take the last slot. `None`: over a limit.
async fn insert_running(
    pool: &sqlx::SqlitePool,
    user_id: i64,
    draft: NewDraft<'_>,
    now: i64,
) -> Result<Option<sqlx::sqlite::SqliteRow>, sqlx::Error> {
    sqlx::query(concat!(
        "INSERT INTO import_drafts (user_id, target, source_kind, source_url, use_ai, status, \
         locale, created_at) SELECT ?1, ?2, ?3, ?4, ?5, 'running', ?6, ?7 \
         WHERE (SELECT COUNT(*) FROM import_drafts WHERE user_id = ?1 AND status = 'running') < ?8 \
         AND (SELECT COUNT(*) FROM import_drafts WHERE user_id = ?1) < ?9 RETURNING ",
        columns!()
    ))
    .bind(user_id)
    .bind(draft.target)
    .bind(draft.source_kind)
    .bind(draft.source_url)
    .bind(i64::from(draft.use_ai))
    .bind(draft.locale)
    .bind(now)
    .bind(MAX_RUNNING)
    .bind(MAX_STORED)
    .fetch_optional(pool)
    .await
}

/// Wait for an import task for at most `limit`. A task that runs too long is aborted and one that
/// panicked is reported; both come back as an error answer so the draft always ends up `failed`.
async fn guarded<T>(
    limit: std::time::Duration,
    mut job: JoinHandle<Result<T, Box<Response>>>,
) -> Result<T, Box<Response>> {
    match tokio::time::timeout(limit, &mut job).await {
        Ok(Ok(result)) => result,
        Ok(Err(_)) => {
            tracing::error!(component = "imports", "imports.draft_panicked");
            Err(Box::new(api_error(
                StatusCode::INTERNAL_SERVER_ERROR,
                "import_failed",
                "The import failed unexpectedly. Try again.",
            )))
        }
        Err(_) => {
            job.abort();
            tracing::warn!(component = "imports", "imports.draft_timed_out");
            Err(Box::new(api_error(
                StatusCode::GATEWAY_TIMEOUT,
                "import_timeout",
                "The import took too long. Try again.",
            )))
        }
    }
}

/// Store a failed draft (unless it was dismissed or finished meanwhile).
async fn fail_draft(pool: &sqlx::SqlitePool, id: i64, status: i64, body: Option<String>, now: i64) {
    let stored = sqlx::query(
        "UPDATE import_drafts SET status = 'failed', error_status = ?, error_json = ?, \
         finished_at = ? WHERE id = ? AND status = 'running'",
    )
    .bind(status)
    .bind(body)
    .bind(now)
    .bind(id)
    .execute(pool)
    .await;
    if stored.is_err() {
        tracing::warn!(
            component = "imports",
            draft = id,
            "imports.draft_store_failed"
        );
    }
}

/// The import itself; its result or error is stored unless the draft was dismissed meanwhile.
async fn run(
    state: ApiV2State,
    imports: crate::import_service::ImportContext,
    user_id: i64,
    id: i64,
    request: PreviewRequest,
) {
    let job_state = state.clone();
    let job =
        tokio::spawn(async move { build_preview(&job_state, &imports, user_id, request).await });
    let result = guarded(IMPORT_TIMEOUT, job).await;
    let now = chrono::Utc::now().timestamp();
    let pool = &state.app.pool;
    let stored = match result {
        Ok(data) => {
            let title = if target_is_yarn(&data) {
                data.draft.yarn.as_ref().and_then(|yarn| yarn.name.clone())
            } else {
                data.draft.project.name.clone()
            }
            .map(|title| title.trim().chars().take(512).collect::<String>())
            .filter(|title| !title.is_empty());
            let image_url = data
                .draft
                .project
                .image_urls
                .first()
                .or_else(|| {
                    data.draft
                        .yarn
                        .as_ref()
                        .and_then(|yarn| yarn.image_urls.first())
                })
                .filter(|url| url.len() <= 2048)
                .cloned();
            let Ok(json) = serde_json::to_string(&data) else {
                // Never leave the row `running`.
                fail_draft(pool, id, 500, None, now).await;
                return;
            };
            sqlx::query(
                "UPDATE import_drafts SET status = 'ready', preview_json = ?, title = ?, \
                 image_url = ?, finished_at = ? WHERE id = ? AND status = 'running'",
            )
            .bind(json)
            .bind(title)
            .bind(image_url)
            .bind(now)
            .bind(id)
            .execute(pool)
            .await
        }
        Err(response) => {
            let response = *response;
            let status = i64::from(response.status().as_u16());
            let body = to_bytes(response.into_body(), MAX_ERROR_BYTES)
                .await
                .ok()
                .and_then(|bytes| String::from_utf8(bytes.to_vec()).ok())
                .filter(|body| RawValue::from_string(body.clone()).is_ok());
            fail_draft(pool, id, status, body, now).await;
            return;
        }
    };
    if stored.is_err() {
        tracing::warn!(
            component = "imports",
            draft = id,
            "imports.draft_store_failed"
        );
    }
}

/// A yarn import's preview has the yarn's details and no project name.
fn target_is_yarn(data: &super::imports::PreviewData) -> bool {
    data.draft.yarn.is_some() && data.draft.project.name.is_none()
}

async fn list(State(state): State<ApiV2State>, headers: HeaderMap) -> Response {
    let user_id = match resource_user(&state.app, &headers).await {
        Ok(user_id) => user_id,
        Err(response) => return *response,
    };
    let rows = sqlx::query(concat!(
        "SELECT ",
        columns!(),
        " FROM import_drafts WHERE user_id = ? ORDER BY created_at DESC, id DESC"
    ))
    .bind(user_id)
    .fetch_all(&state.app.pool)
    .await;
    match rows {
        Ok(rows) => Json(Envelope {
            data: rows.iter().map(|row| dto(row, None)).collect::<Vec<_>>(),
        })
        .into_response(),
        Err(_) => database_error(),
    }
}

async fn show(
    State(state): State<ApiV2State>,
    headers: HeaderMap,
    Path(id): Path<i64>,
) -> Response {
    let user_id = match resource_user(&state.app, &headers).await {
        Ok(user_id) => user_id,
        Err(response) => return *response,
    };
    let row = sqlx::query(concat!(
        "SELECT ",
        columns!(),
        ", preview_json FROM import_drafts WHERE id = ? AND user_id = ?"
    ))
    .bind(id)
    .bind(user_id)
    .fetch_optional(&state.app.pool)
    .await;
    match row {
        Ok(Some(row)) => {
            let preview: Option<String> = row.get("preview_json");
            Json(Envelope {
                data: dto(&row, preview),
            })
            .into_response()
        }
        Ok(None) => not_found(),
        Err(_) => database_error(),
    }
}

async fn dismiss(
    State(state): State<ApiV2State>,
    headers: HeaderMap,
    Path(id): Path<i64>,
) -> Response {
    let user_id = match resource_mutation_user(&state.app, &headers).await {
        Ok(user_id) => user_id,
        Err(response) => return *response,
    };
    match sqlx::query("DELETE FROM import_drafts WHERE id = ? AND user_id = ?")
        .bind(id)
        .bind(user_id)
        .execute(&state.app.pool)
        .await
    {
        Ok(result) if result.rows_affected() > 0 => StatusCode::NO_CONTENT.into_response(),
        Ok(_) => not_found(),
        Err(_) => database_error(),
    }
}

#[cfg(test)]
mod tests {
    use std::time::Duration;

    use super::*;

    async fn body_code(response: Response) -> String {
        let bytes = to_bytes(response.into_body(), MAX_ERROR_BYTES)
            .await
            .unwrap();
        let json: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
        json["error"]["code"].as_str().unwrap().to_owned()
    }

    #[tokio::test]
    async fn a_hanging_import_times_out_with_an_error_answer() {
        let job: JoinHandle<Result<(), Box<Response>>> = tokio::spawn(async {
            std::future::pending::<()>().await;
            Ok(())
        });
        let Err(response) = guarded(Duration::from_millis(20), job).await else {
            panic!("a hanging import must fail");
        };
        assert_eq!(response.status(), StatusCode::GATEWAY_TIMEOUT);
        assert_eq!(body_code(*response).await, "import_timeout");
    }

    #[tokio::test]
    async fn a_panicking_import_becomes_an_error_answer() {
        let job: JoinHandle<Result<(), Box<Response>>> = tokio::spawn(async {
            panic!("pipeline bug");
        });
        let Err(response) = guarded(Duration::from_secs(5), job).await else {
            panic!("a panicking import must fail");
        };
        assert_eq!(response.status(), StatusCode::INTERNAL_SERVER_ERROR);
        assert_eq!(body_code(*response).await, "import_failed");
    }

    #[tokio::test]
    async fn a_finished_import_passes_through() {
        let job: JoinHandle<Result<u8, Box<Response>>> = tokio::spawn(async { Ok(7) });
        assert!(matches!(guarded(Duration::from_secs(5), job).await, Ok(7)));
    }

    #[tokio::test]
    async fn concurrent_starts_cannot_exceed_the_running_limit() {
        let pool = crate::db::connect("sqlite::memory:").await.unwrap();
        let user = crate::db::create_user(
            &pool,
            "knitter@example.test",
            "a-long-test-password".to_owned(),
        )
        .await
        .unwrap();
        let attempts = (0..8).map(|_| {
            let pool = pool.clone();
            tokio::spawn(async move {
                insert_running(
                    &pool,
                    user,
                    NewDraft {
                        target: "project",
                        source_kind: "text",
                        source_url: None,
                        use_ai: false,
                        locale: "en",
                    },
                    1,
                )
                .await
                .unwrap()
                .is_some()
            })
        });
        let mut started = 0;
        for attempt in attempts {
            started += i64::from(attempt.await.unwrap());
        }
        assert_eq!(started, MAX_RUNNING);
        let running: i64 = sqlx::query_scalar(
            "SELECT COUNT(*) FROM import_drafts WHERE user_id = ? AND status = 'running'",
        )
        .bind(user)
        .fetch_one(&pool)
        .await
        .unwrap();
        assert_eq!(running, MAX_RUNNING);
        // A finished import frees a slot again.
        sqlx::query("UPDATE import_drafts SET status = 'ready' WHERE id = (SELECT MIN(id) FROM import_drafts)")
            .execute(&pool)
            .await
            .unwrap();
        assert!(
            insert_running(
                &pool,
                user,
                NewDraft {
                    target: "project",
                    source_kind: "text",
                    source_url: None,
                    use_ai: false,
                    locale: "en",
                },
                2,
            )
            .await
            .unwrap()
            .is_some()
        );
    }
}
