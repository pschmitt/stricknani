//! Registered media is streamed with a revalidating private cache policy and a strong ETag (the
//! global security layer keeps it), and the optional media quota refuses uploads over the limit.

use axum::body::Body;
use axum::http::{Request, StatusCode};
use http_body_util::BodyExt;
use sha2::{Digest, Sha256};
use sqlx::SqlitePool;
use std::io::Cursor;
use stricknani_server::{db, media, quota::Quotas, security};
use tower::ServiceExt;

const TOKEN: &str = "media-cache-owner-token";

struct Harness {
    app: axum::Router,
    pool: SqlitePool,
    root: tempfile::TempDir,
    project_id: i64,
}

fn router(pool: &SqlitePool, root: &std::path::Path, quotas: Quotas) -> axum::Router {
    let state = db::AppState::new(pool.clone())
        .with_media_root(root.to_path_buf())
        .with_quotas(quotas);
    media::router()
        .with_state(state)
        .layer(axum::middleware::from_fn(security::security_headers))
}

async fn harness(quotas: Quotas) -> Harness {
    let root = tempfile::tempdir().unwrap();
    let pool = db::connect("sqlite::memory:").await.unwrap();
    let owner =
        sqlx::query("INSERT INTO users (email, password_hash) VALUES ('o@example.test', 'x')")
            .execute(&pool)
            .await
            .unwrap()
            .last_insert_rowid();
    sqlx::query(
        "INSERT INTO api_tokens (user_id, name, token_hash, created_at) \
         VALUES (?, 'test', ?, unixepoch())",
    )
    .bind(owner)
    .bind(hex::encode(Sha256::digest(TOKEN.as_bytes())))
    .execute(&pool)
    .await
    .unwrap();
    let project_id = sqlx::query(
        "INSERT INTO projects (owner_id, name, tags, created_at, updated_at) \
         VALUES (?, 'P', '[]', '2020-01-01T00:00:00.000000Z', '2020-01-01T00:00:00.000000Z')",
    )
    .bind(owner)
    .execute(&pool)
    .await
    .unwrap()
    .last_insert_rowid();
    Harness {
        app: router(&pool, root.path(), quotas),
        pool,
        root,
        project_id,
    }
}

fn png() -> Vec<u8> {
    let mut out = Cursor::new(Vec::new());
    image::DynamicImage::new_rgba8(2, 2)
        .write_to(&mut out, image::ImageFormat::Png)
        .unwrap();
    out.into_inner()
}

fn upload(project_id: i64, bytes: &[u8]) -> Request<Body> {
    let boundary = "cache-boundary";
    let mut body = format!(
        "--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\nContent-Type: image/png\r\n\r\n"
    )
    .into_bytes();
    body.extend_from_slice(bytes);
    body.extend_from_slice(format!("\r\n--{boundary}--\r\n").as_bytes());
    Request::post(format!("/api/v1/projects/{project_id}/images/title"))
        .header("authorization", format!("Bearer {TOKEN}"))
        .header(
            "content-type",
            format!("multipart/form-data; boundary={boundary}"),
        )
        .body(Body::from(body))
        .unwrap()
}

fn request(method: &str, path: &str, extra: Option<(&str, &str)>) -> Request<Body> {
    let mut builder = Request::builder()
        .method(method)
        .uri(path)
        .header("authorization", format!("Bearer {TOKEN}"));
    if let Some((name, value)) = extra {
        builder = builder.header(name, value);
    }
    builder.body(Body::empty()).unwrap()
}

#[tokio::test]
async fn media_is_revalidated_with_a_strong_etag_and_streamed() {
    let h = harness(Quotas::default()).await;
    let bytes = png();
    let uploaded = h
        .app
        .clone()
        .oneshot(upload(h.project_id, &bytes))
        .await
        .unwrap();
    assert_eq!(uploaded.status(), StatusCode::CREATED);
    let uploaded: serde_json::Value =
        serde_json::from_slice(&uploaded.into_body().collect().await.unwrap().to_bytes()).unwrap();
    let url = uploaded["url"].as_str().unwrap().to_owned();
    let thumb = uploaded["thumbnail_url"].as_str().unwrap().to_owned();

    let first = h
        .app
        .clone()
        .oneshot(request("GET", &url, None))
        .await
        .unwrap();
    assert_eq!(first.status(), StatusCode::OK);
    // The security layer keeps the handler's own policy.
    assert_eq!(
        first.headers()["cache-control"],
        "private, max-age=300, must-revalidate"
    );
    assert_eq!(first.headers()["x-content-type-options"], "nosniff");
    assert_eq!(first.headers()["vary"], "Cookie, Authorization");
    let etag = first.headers()["etag"].to_str().unwrap().to_owned();
    assert!(etag.starts_with('"') && etag.ends_with('"') && !etag.starts_with("W/"));
    let length: usize = first.headers()["content-length"]
        .to_str()
        .unwrap()
        .parse()
        .unwrap();
    let body = first.into_body().collect().await.unwrap().to_bytes();
    assert_eq!(body.len(), length);
    assert!(!body.is_empty());

    // Same tag: 304 without a body, still with the policy and the tag.
    let not_modified = h
        .app
        .clone()
        .oneshot(request("GET", &url, Some(("if-none-match", &etag))))
        .await
        .unwrap();
    assert_eq!(not_modified.status(), StatusCode::NOT_MODIFIED);
    assert_eq!(not_modified.headers()["etag"], etag.as_str());
    assert_eq!(
        not_modified.headers()["cache-control"],
        "private, max-age=300, must-revalidate"
    );
    assert!(
        not_modified
            .into_body()
            .collect()
            .await
            .unwrap()
            .to_bytes()
            .is_empty()
    );
    // A list and a weak form match; another tag does not.
    let weak = format!("\"other\", W/{etag}");
    let matched = h
        .app
        .clone()
        .oneshot(request("GET", &url, Some(("if-none-match", &weak))))
        .await
        .unwrap();
    assert_eq!(matched.status(), StatusCode::NOT_MODIFIED);
    let stale = h
        .app
        .clone()
        .oneshot(request("GET", &url, Some(("if-none-match", "\"stale\""))))
        .await
        .unwrap();
    assert_eq!(stale.status(), StatusCode::OK);

    // HEAD: headers only.
    let head = h
        .app
        .clone()
        .oneshot(request("HEAD", &url, None))
        .await
        .unwrap();
    assert_eq!(head.status(), StatusCode::OK);
    assert_eq!(head.headers()["etag"], etag.as_str());
    assert!(
        head.into_body()
            .collect()
            .await
            .unwrap()
            .to_bytes()
            .is_empty()
    );

    // The thumbnail has its own tag.
    let thumbnail = h
        .app
        .clone()
        .oneshot(request("GET", &thumb, None))
        .await
        .unwrap();
    assert_eq!(thumbnail.status(), StatusCode::OK);
    assert_ne!(thumbnail.headers()["etag"], etag.as_str());

    // Revalidation never skips authorization: no credentials, no 304.
    let anonymous = h
        .app
        .clone()
        .oneshot(
            Request::get(&url)
                .header("if-none-match", &etag)
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert!(anonymous.status().is_client_error());
    assert_eq!(anonymous.headers()["cache-control"], "private, no-store");
}

#[tokio::test]
async fn media_quota_refuses_uploads_over_the_limit() {
    let unlimited = harness(Quotas::default()).await;
    let bytes = png();
    let ok = unlimited
        .app
        .clone()
        .oneshot(upload(unlimited.project_id, &bytes))
        .await
        .unwrap();
    assert_eq!(ok.status(), StatusCode::CREATED);
    let used: i64 = sqlx::query_scalar("SELECT COALESCE(SUM(size_bytes), 0) FROM media_files")
        .fetch_one(&unlimited.pool)
        .await
        .unwrap();
    assert!(used > 0);

    // The same database with a limit of exactly what is used: the next upload is refused and
    // nothing is stored.
    let limited = router(
        &unlimited.pool,
        unlimited.root.path(),
        Quotas {
            media_bytes: Some(used as u64),
            items: None,
        },
    );
    let refused = limited
        .oneshot(upload(unlimited.project_id, &bytes))
        .await
        .unwrap();
    assert_eq!(refused.status(), StatusCode::PAYLOAD_TOO_LARGE);
    let body: serde_json::Value =
        serde_json::from_slice(&refused.into_body().collect().await.unwrap().to_bytes()).unwrap();
    assert_eq!(body["detail"], "quota_exceeded");
    let rows: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM media_files")
        .fetch_one(&unlimited.pool)
        .await
        .unwrap();
    assert_eq!(rows, 1);
}
