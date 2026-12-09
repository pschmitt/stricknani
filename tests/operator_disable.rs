//! `disable-user` (operator CLI) shares the administrator switch's rules: last active
//! administrator guard, token revocation and an audit entry with the system as the actor.

use sqlx::SqlitePool;
use stricknani_server::{db, operator_account};

async fn account(pool: &SqlitePool, email: &str, admin: bool) -> i64 {
    let id = db::create_user(pool, email, "a-long-test-password".to_owned())
        .await
        .unwrap();
    sqlx::query("UPDATE users SET is_admin = ? WHERE id = ?")
        .bind(admin)
        .bind(id)
        .execute(pool)
        .await
        .unwrap();
    id
}

async fn token(pool: &SqlitePool, user: i64, hash: &str, purpose: &str) {
    sqlx::query(
        "INSERT INTO api_tokens (user_id, name, token_hash, created_at, purpose) \
         VALUES (?, 'test', ?, unixepoch(), ?)",
    )
    .bind(user)
    .bind(hash)
    .bind(purpose)
    .execute(pool)
    .await
    .unwrap();
}

#[tokio::test]
async fn disabling_revokes_tokens_and_sessions_and_is_audited() {
    let pool = db::connect("sqlite::memory:").await.unwrap();
    account(&pool, "admin@example.test", true).await;
    let user = account(&pool, "knitter@example.test", false).await;
    token(&pool, user, "pat", "api").await;
    token(&pool, user, "session", "browser").await;

    operator_account::disable_user(&pool, " Knitter@Example.test ")
        .await
        .unwrap();

    let active: i64 = sqlx::query_scalar("SELECT active FROM users WHERE id = ?")
        .bind(user)
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(active, 0);
    let unrevoked: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM api_tokens WHERE user_id = ? AND revoked_at IS NULL",
    )
    .bind(user)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(unrevoked, 0, "re-enabling must not bring a token back");
    let (actor, kind, name): (Option<i64>, String, String) = sqlx::query_as(
        "SELECT actor_user_id, client_kind, resource_name_snapshot FROM audit_events \
         WHERE entity_type = 'user' AND entity_id = ? AND action = 'account_disabled'",
    )
    .bind(user)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(actor, None);
    assert_eq!(kind, "system");
    assert_eq!(name, "knitter@example.test");
}

#[tokio::test]
async fn the_last_active_administrator_cannot_be_disabled() {
    let pool = db::connect("sqlite::memory:").await.unwrap();
    let admin = account(&pool, "admin@example.test", true).await;
    token(&pool, admin, "pat", "api").await;

    assert_eq!(
        operator_account::disable_user(&pool, "admin@example.test").await,
        Err("cannot disable the last administrator")
    );
    let active: i64 = sqlx::query_scalar("SELECT active FROM users WHERE id = ?")
        .bind(admin)
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(active, 1);
    let revoked: i64 =
        sqlx::query_scalar("SELECT count(*) FROM api_tokens WHERE revoked_at IS NOT NULL")
            .fetch_one(&pool)
            .await
            .unwrap();
    assert_eq!(revoked, 0);

    // With a second administrator the first can go.
    account(&pool, "second@example.test", true).await;
    operator_account::disable_user(&pool, "admin@example.test")
        .await
        .unwrap();
}

#[tokio::test]
async fn an_unknown_account_is_an_error() {
    let pool = db::connect("sqlite::memory:").await.unwrap();
    assert_eq!(
        operator_account::disable_user(&pool, "nobody@example.test").await,
        Err("unknown user")
    );
}
