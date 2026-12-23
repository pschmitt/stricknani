//! Idempotent creates (`Idempotency-Key`), optional per-user item quotas, the key purge and the
//! batched media loading behind sync pages.

use axum::{
    body::Body,
    http::{Request, StatusCode},
};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use sqlx::SqlitePool;
use stricknani_server::{app_with_state, db, quota::Quotas};
use tower::ServiceExt;

fn pat(name: &str) -> String {
    format!("idem-{name}-api-pat")
}

async fn seed_user(pool: &SqlitePool, name: &str) -> i64 {
    let id = sqlx::query("INSERT INTO users (email, password_hash) VALUES (?, 'test-only-hash')")
        .bind(format!("{name}@example.test"))
        .execute(pool)
        .await
        .unwrap()
        .last_insert_rowid();
    sqlx::query(
        "INSERT INTO api_tokens (user_id, name, token_hash, created_at, expires_at, purpose) \
         VALUES (?, 'fixture', ?, unixepoch(), unixepoch() + 86400, 'api')",
    )
    .bind(id)
    .bind(hex::encode(Sha256::digest(pat(name).as_bytes())))
    .execute(pool)
    .await
    .unwrap();
    id
}

async fn fixture(quotas: Quotas) -> (axum::Router, SqlitePool) {
    let pool = db::connect("sqlite::memory:").await.unwrap();
    seed_user(&pool, "ann").await;
    seed_user(&pool, "bob").await;
    let state = db::AppState::new(pool.clone()).with_quotas(quotas);
    (app_with_state(state), pool)
}

async fn call(
    app: &axum::Router,
    method: &str,
    path: &str,
    who: &str,
    key: Option<&str>,
    body: Option<Value>,
) -> (StatusCode, Value) {
    let mut request = Request::builder()
        .method(method)
        .uri(path)
        .header("authorization", format!("Bearer {}", pat(who)));
    if let Some(key) = key {
        // Raw bytes: the http crate refuses non-ASCII text from a `&str`, but a client can still
        // send it, and the server must answer 400 rather than accept it.
        request = request.header(
            "idempotency-key",
            axum::http::HeaderValue::from_bytes(key.as_bytes()).unwrap(),
        );
    }
    if body.is_some() {
        request = request.header("content-type", "application/json");
    }
    let response = app
        .clone()
        .oneshot(
            request
                .body(body.map_or_else(Body::empty, |b| Body::from(b.to_string())))
                .unwrap(),
        )
        .await
        .unwrap();
    let status = response.status();
    let bytes = response.into_body().collect().await.unwrap().to_bytes();
    (
        status,
        serde_json::from_slice(&bytes).unwrap_or(Value::Null),
    )
}

async fn count(pool: &SqlitePool, table: &str) -> i64 {
    sqlx::query_scalar(sqlx::AssertSqlSafe(format!("SELECT COUNT(*) FROM {table}")))
        .fetch_one(pool)
        .await
        .unwrap()
}

#[tokio::test]
async fn project_create_with_a_repeated_key_returns_the_same_project() {
    let (app, pool) = fixture(Quotas::default()).await;
    let body = json!({"name": "Socks"});
    let (status, first) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("key-1"),
        Some(body.clone()),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    let (status, second) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("key-1"),
        Some(body.clone()),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(first["data"]["id"], second["data"]["id"]);
    assert_eq!(first["data"]["name"], second["data"]["name"]);
    assert_eq!(count(&pool, "projects").await, 1);
    assert_eq!(count(&pool, "idempotency_keys").await, 1);

    // No key: every request creates. Another key: another project.
    let (_, third) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        None,
        Some(body.clone()),
    )
    .await;
    let (_, fourth) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("key-2"),
        Some(body),
    )
    .await;
    assert_ne!(third["data"]["id"], first["data"]["id"]);
    assert_ne!(fourth["data"]["id"], first["data"]["id"]);
    assert_eq!(count(&pool, "projects").await, 3);
}

#[tokio::test]
async fn yarn_create_with_a_repeated_key_returns_the_same_yarn() {
    let (app, pool) = fixture(Quotas::default()).await;
    let body = json!({"name": "Merino"});
    let (status, first) = call(
        &app,
        "POST",
        "/api/v2/yarns",
        "ann",
        Some("yarn_key"),
        Some(body.clone()),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    let (status, second) = call(
        &app,
        "POST",
        "/api/v2/yarns",
        "ann",
        Some("yarn_key"),
        Some(body.clone()),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(first["data"]["id"], second["data"]["id"]);
    assert_eq!(count(&pool, "yarns").await, 1);
    // The key space is per kind: the same key creates a project next to the yarn.
    let (status, project) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("yarn_key"),
        Some(json!({"name": "Hat"})),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    assert!(project["data"]["id"].is_i64());
    assert_eq!(count(&pool, "projects").await, 1);
}

#[tokio::test]
async fn keys_of_different_users_never_collide() {
    let (app, pool) = fixture(Quotas::default()).await;
    let body = json!({"name": "Shared name"});
    let (_, ann) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("same-key"),
        Some(body.clone()),
    )
    .await;
    let (status, bob) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "bob",
        Some("same-key"),
        Some(body),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    assert_ne!(ann["data"]["id"], bob["data"]["id"]);
    assert_eq!(count(&pool, "projects").await, 2);
}

#[tokio::test]
async fn malformed_keys_are_rejected() {
    let (app, pool) = fixture(Quotas::default()).await;
    let body = json!({"name": "Socks"});
    let long = "a".repeat(129);
    for key in ["has space", "slash/", "ümlaut", long.as_str()] {
        let (status, error) = call(
            &app,
            "POST",
            "/api/v2/projects",
            "ann",
            Some(key),
            Some(body.clone()),
        )
        .await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{key}");
        assert_eq!(error["error"]["code"], "invalid_idempotency_key");
        let (status, _) = call(
            &app,
            "POST",
            "/api/v2/yarns",
            "ann",
            Some(key),
            Some(json!({"name": "Y"})),
        )
        .await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{key}");
    }
    let longest = "a".repeat(128);
    let (status, _) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some(&longest),
        Some(body),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(count(&pool, "projects").await, 1);
}

#[tokio::test]
async fn repeat_after_delete_is_a_conflict() {
    let (app, pool) = fixture(Quotas::default()).await;
    let (_, created) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("gone"),
        Some(json!({"name": "Socks"})),
    )
    .await;
    let id = created["data"]["id"].as_i64().unwrap();
    let (status, _) = call(
        &app,
        "DELETE",
        &format!("/api/v2/projects/{id}"),
        "ann",
        None,
        None,
    )
    .await;
    assert!(status.is_success(), "{status}");
    let (status, error) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("gone"),
        Some(json!({"name": "Socks"})),
    )
    .await;
    assert_eq!(status, StatusCode::CONFLICT);
    assert_eq!(error["error"]["code"], "idempotency_key_reused");
    // Nothing new was created for the repeat.
    assert_eq!(count(&pool, "projects").await, 1);
}

#[tokio::test]
async fn expired_keys_are_purged_and_the_table_is_unique_per_user_and_kind() {
    let (app, pool) = fixture(Quotas::default()).await;
    call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("fresh"),
        Some(json!({"name": "Socks"})),
    )
    .await;
    let user: i64 = sqlx::query_scalar("SELECT id FROM users WHERE email = 'ann@example.test'")
        .fetch_one(&pool)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO idempotency_keys (user_id, kind, key, resource_id, created_at) \
         VALUES (?, 'project', 'old', 99, '2000-01-01T00:00:00.000000Z')",
    )
    .bind(user)
    .execute(&pool)
    .await
    .unwrap();
    let duplicate = sqlx::query(
        "INSERT INTO idempotency_keys (user_id, kind, key, resource_id, created_at) \
         VALUES (?, 'project', 'old', 100, '2026-01-01T00:00:00.000000Z')",
    )
    .bind(user)
    .execute(&pool)
    .await;
    assert!(duplicate.is_err(), "unique on (user, kind, key)");
    let invalid_kind = sqlx::query(
        "INSERT INTO idempotency_keys (user_id, kind, key, resource_id, created_at) \
         VALUES (?, 'category', 'k', 1, '2026-01-01T00:00:00.000000Z')",
    )
    .bind(user)
    .execute(&pool)
    .await;
    assert!(
        invalid_kind.is_err(),
        "only project, yarn and media keys exist"
    );

    let removed = stricknani_server::idempotency::purge_expired_idempotency_keys(&pool)
        .await
        .unwrap();
    assert_eq!(removed, 1);
    let left: Vec<String> = sqlx::query_scalar("SELECT key FROM idempotency_keys")
        .fetch_all(&pool)
        .await
        .unwrap();
    assert_eq!(left, ["fresh"]);

    // Deleting the account removes its keys.
    sqlx::query("DELETE FROM users WHERE id = ?")
        .bind(user)
        .execute(&pool)
        .await
        .unwrap();
    assert_eq!(count(&pool, "idempotency_keys").await, 0);
}

#[tokio::test]
async fn item_quota_limits_projects_and_yarns_but_not_replays() {
    let (app, pool) = fixture(Quotas::new(None, Some(2))).await;
    let (status, _) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("first"),
        Some(json!({"name": "One"})),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    let (status, _) = call(
        &app,
        "POST",
        "/api/v2/yarns",
        "ann",
        None,
        Some(json!({"name": "Two"})),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    let (status, error) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        None,
        Some(json!({"name": "Three"})),
    )
    .await;
    assert_eq!(status, StatusCode::UNPROCESSABLE_ENTITY);
    assert_eq!(error["error"]["code"], "quota_exceeded");
    let (status, error) = call(
        &app,
        "POST",
        "/api/v2/yarns",
        "ann",
        None,
        Some(json!({"name": "Four"})),
    )
    .await;
    assert_eq!(status, StatusCode::UNPROCESSABLE_ENTITY);
    assert_eq!(error["error"]["code"], "quota_exceeded");
    // A resend of the first create still answers with the existing project.
    let (status, replay) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "ann",
        Some("first"),
        Some(json!({"name": "One"})),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(replay["data"]["name"], "One");
    // Other users have their own allowance.
    let (status, _) = call(
        &app,
        "POST",
        "/api/v2/projects",
        "bob",
        None,
        Some(json!({"name": "Bob"})),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(count(&pool, "projects").await, 2);
    assert_eq!(count(&pool, "yarns").await, 1);
}

#[tokio::test]
async fn sync_pages_with_several_items_match_the_detail_endpoints() {
    let (app, pool) = fixture(Quotas::default()).await;
    let owner: i64 = sqlx::query_scalar("SELECT id FROM users WHERE email = 'ann@example.test'")
        .fetch_one(&pool)
        .await
        .unwrap();
    let mut public_id = 0_i64;
    let mut project_ids = Vec::new();
    for index in 0..4 {
        let (_, created) = call(
            &app,
            "POST",
            "/api/v2/projects",
            "ann",
            None,
            Some(json!({"name": format!("Project {index}"), "steps": [{"title": "Cast on"}]})),
        )
        .await;
        let id = created["data"]["id"].as_i64().unwrap();
        project_ids.push(id);
        // Three images (the second one is the cover) and one attachment per project; the last
        // project has no media at all.
        if index == 3 {
            continue;
        }
        let step_id: Option<i64> =
            sqlx::query_scalar("SELECT id FROM project_steps WHERE project_id = ?")
                .bind(id)
                .fetch_optional(&pool)
                .await
                .unwrap();
        for (kind, position, cover) in [
            ("title", 2, 0),
            ("title", 1, 1),
            ("step", 0, 0),
            ("attachment", 0, 0),
        ] {
            public_id += 1;
            sqlx::query(
                "INSERT INTO media_files \
                 (owner_id,project_id,step_id,kind,public_id,filename,original_filename,content_type, \
                  size_bytes,position,is_primary,is_project_cover) \
                 VALUES (?,?,?,?,?,?,?,'image/png',1,?,0,?)",
            )
            .bind(owner)
            .bind(id)
            .bind(step_id.filter(|_| kind == "step"))
            .bind(kind)
            .bind(public_id)
            .bind(format!("m-{public_id}.png"))
            .bind(format!("m-{public_id}.png"))
            .bind(position)
            .bind(cover)
            .execute(&pool)
            .await
            .unwrap();
        }
    }
    let mut yarn_ids = Vec::new();
    for index in 0..3 {
        let (_, created) = call(
            &app,
            "POST",
            "/api/v2/yarns",
            "ann",
            None,
            Some(json!({"name": format!("Yarn {index}")})),
        )
        .await;
        let id = created["data"]["id"].as_i64().unwrap();
        yarn_ids.push(id);
        for (position, primary) in [(1, 0), (0, 1)] {
            public_id += 1000;
            sqlx::query(
                "INSERT INTO media_files \
                 (owner_id,yarn_id,kind,public_id,filename,original_filename,content_type, \
                  size_bytes,position,is_primary) \
                 VALUES (?,?,'photo',?,?,?,'image/png',1,?,?)",
            )
            .bind(owner)
            .bind(id)
            .bind(public_id)
            .bind(format!("y-{public_id}.png"))
            .bind(format!("y-{public_id}.png"))
            .bind(position)
            .bind(primary)
            .execute(&pool)
            .await
            .unwrap();
        }
    }

    let (status, sync) = call(&app, "GET", "/api/v2/sync/projects", "ann", None, None).await;
    assert_eq!(status, StatusCode::OK);
    let updated = sync["data"]["updated"].as_array().unwrap();
    assert_eq!(updated.len(), project_ids.len());
    for item in updated {
        let id = item["id"].as_i64().unwrap();
        let (_, detail) = call(
            &app,
            "GET",
            &format!("/api/v2/projects/{id}"),
            "ann",
            None,
            None,
        )
        .await;
        for field in ["images", "attachments", "preview_url"] {
            assert_eq!(item[field], detail["data"][field], "project {id} {field}");
        }
    }
    let with_media = updated
        .iter()
        .filter(|item| !item["images"].as_array().unwrap().is_empty());
    assert_eq!(with_media.count(), 3);

    let (status, sync) = call(&app, "GET", "/api/v2/sync/yarns", "ann", None, None).await;
    assert_eq!(status, StatusCode::OK);
    let updated = sync["data"]["updated"].as_array().unwrap();
    assert_eq!(updated.len(), yarn_ids.len());
    for item in updated {
        let id = item["id"].as_i64().unwrap();
        let (_, detail) = call(
            &app,
            "GET",
            &format!("/api/v2/yarns/{id}"),
            "ann",
            None,
            None,
        )
        .await;
        for field in ["photos", "preview_url"] {
            assert_eq!(item[field], detail["data"][field], "yarn {id} {field}");
        }
        assert_eq!(item["photos"].as_array().unwrap().len(), 2);
    }
}
