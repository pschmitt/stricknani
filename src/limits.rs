//! Request-level limits: a deadline for requests that should never run long.
//!
//! The deadline covers the time until the response head is produced (including reading an upload
//! body), not the streaming of a response body, so downloads are never cut off.

use std::time::Duration;

use axum::{
    Json,
    extract::Request,
    http::{Method, StatusCode, header},
    middleware::Next,
    response::{IntoResponse, Response},
};

/// Ordinary requests.
pub(crate) const DEFAULT_TIMEOUT: Duration = Duration::from_secs(60);
/// Multipart uploads: a large photo over a slow mobile connection needs minutes.
pub(crate) const UPLOAD_TIMEOUT: Duration = Duration::from_secs(600);

/// Path fragments of endpoints that legitimately run long (imports with AI or page fetches, OCR,
/// archiving, backups and restores, data export and import, streams and downloads).
const LONG_RUNNING: &[&str] = &[
    "/import",
    "/ocr",
    "/archive",
    "/backups",
    "/restore",
    "/export",
    "/events",
    "/stream",
    "/download",
];

fn timeout_for(method: &Method, path: &str, content_type: Option<&str>) -> Option<Duration> {
    if LONG_RUNNING.iter().any(|fragment| path.contains(fragment)) {
        return None;
    }
    if matches!(*method, Method::POST | Method::PUT | Method::PATCH)
        && content_type.is_some_and(|value| value.starts_with("multipart/"))
    {
        return Some(UPLOAD_TIMEOUT);
    }
    Some(DEFAULT_TIMEOUT)
}

/// Answer `408 request_timeout` when a handler runs past its deadline.
pub(crate) async fn request_timeout(request: Request, next: Next) -> Response {
    let content_type = request
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|value| value.to_str().ok());
    let limit = timeout_for(request.method(), request.uri().path(), content_type);
    let Some(limit) = limit else {
        return next.run(request).await;
    };
    with_deadline(limit, next.run(request)).await
}

async fn with_deadline(limit: Duration, response: impl Future<Output = Response>) -> Response {
    match tokio::time::timeout(limit, response).await {
        Ok(response) => response,
        Err(_) => (
            StatusCode::REQUEST_TIMEOUT,
            Json(serde_json::json!({
                "error": {"code": "request_timeout", "message": "The request took too long"}
            })),
        )
            .into_response(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deadlines_by_route() {
        let get = Method::GET;
        let post = Method::POST;
        assert_eq!(
            timeout_for(&get, "/api/v2/projects", None),
            Some(DEFAULT_TIMEOUT)
        );
        assert_eq!(
            timeout_for(
                &post,
                "/api/v2/projects/1/images",
                Some("multipart/form-data; boundary=x")
            ),
            Some(UPLOAD_TIMEOUT)
        );
        assert_eq!(timeout_for(&post, "/api/v2/imports/url", None), None);
        assert_eq!(
            timeout_for(&get, "/api/v2/admin/backups/x/restore", None),
            None
        );
        assert_eq!(timeout_for(&get, "/api/v2/account/export", None), None);
    }

    #[tokio::test]
    async fn slow_future_times_out() {
        let response = with_deadline(Duration::from_millis(20), async {
            tokio::time::sleep(Duration::from_secs(3600)).await;
            StatusCode::OK.into_response()
        })
        .await;
        assert_eq!(response.status(), StatusCode::REQUEST_TIMEOUT);
        let fast = with_deadline(Duration::from_secs(5), async {
            StatusCode::NO_CONTENT.into_response()
        })
        .await;
        assert_eq!(fast.status(), StatusCode::NO_CONTENT);
    }
}
