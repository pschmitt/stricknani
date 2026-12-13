//! Apply explicit provider configuration changes without stranding local users.

use std::collections::{HashMap, HashSet};

use sqlx::{Row, SqlitePool};

#[derive(Debug, thiserror::Error)]
pub enum ConfigurationError {
    #[error("provider removal would disable the final login method")]
    LastLoginMethod,
    #[error("cannot apply provider configuration")]
    Database(#[from] sqlx::Error),
}

/// Rows moved by [`rename_providers`].
#[derive(Debug, Default, PartialEq, Eq)]
pub struct RenameReport {
    pub identities: u64,
    pub tokens: u64,
    pub proofs: u64,
}

/// Rename stored provider ids from explicitly listed earlier ids to `current`,
/// keeping every identity link and OIDC-origin token valid. Run it before
/// [`reconcile`], which would otherwise treat the old id as a removed provider.
///
/// Never infers anything: with no `previous_ids` it does nothing. Idempotent,
/// since rows already on `current` match nothing. One write transaction covers
/// all tables. Identities move first because the `api_tokens` triggers require
/// a token's provider id to match its identity's. Audit history is left as
/// written.
pub async fn rename_providers(
    pool: &SqlitePool,
    previous_ids: &[String],
    current: &str,
) -> Result<RenameReport, ConfigurationError> {
    let mut report = RenameReport::default();
    if previous_ids.is_empty() {
        return Ok(report);
    }
    let mut tx = crate::db::begin_write(pool).await?;
    for previous in previous_ids.iter().filter(|id| id.as_str() != current) {
        report.identities +=
            sqlx::query("UPDATE oidc_identities SET provider_id = ? WHERE provider_id = ?")
                .bind(current)
                .bind(previous)
                .execute(&mut *tx)
                .await?
                .rows_affected();
        report.tokens +=
            sqlx::query("UPDATE api_tokens SET oidc_provider_id = ? WHERE oidc_provider_id = ?")
                .bind(current)
                .bind(previous)
                .execute(&mut *tx)
                .await?
                .rows_affected();
        report.proofs +=
            sqlx::query("UPDATE auth_reauth_proofs SET provider_id = ? WHERE provider_id = ?")
                .bind(current)
                .bind(previous)
                .execute(&mut *tx)
                .await?
                .rows_affected();
    }
    tx.commit().await?;
    if report != RenameReport::default() {
        tracing::info!(
            identities = report.identities,
            tokens = report.tokens,
            proofs = report.proofs,
            current,
            "renamed OIDC provider id of stored rows"
        );
    }
    Ok(report)
}

/// Revoke credentials for removed providers, preserving every active user's
/// final login method. Call for configured IDs, never for discovery outcomes.
///
/// The check and revocations share SQLite's serialized write transaction.
pub async fn reconcile(
    pool: &SqlitePool,
    enabled_provider_ids: &[String],
) -> Result<(), ConfigurationError> {
    let enabled: HashSet<&str> = enabled_provider_ids.iter().map(String::as_str).collect();
    let mut tx = crate::db::begin_write(pool).await?;
    sqlx::query("UPDATE users SET id = id WHERE active = 1 AND password_enabled = 0")
        .execute(&mut *tx)
        .await?;
    let rows = sqlx::query(
        "SELECT u.id, i.provider_id FROM users u JOIN oidc_identities i ON i.user_id = u.id \
         WHERE u.active = 1 AND u.password_enabled = 0",
    )
    .fetch_all(&mut *tx)
    .await?;
    let mut usable = HashMap::new();
    for row in rows {
        let id: i64 = row.get("id");
        let provider: String = row.get("provider_id");
        let entry = usable.entry(id).or_insert(false);
        *entry |= enabled.contains(provider.as_str());
    }
    if usable.values().any(|has_method| !has_method) {
        return Err(ConfigurationError::LastLoginMethod);
    }
    let providers: Vec<String> = sqlx::query_scalar(
        "SELECT DISTINCT oidc_provider_id FROM api_tokens \
         WHERE auth_origin = 'oidc' AND revoked_at IS NULL AND oidc_provider_id IS NOT NULL",
    )
    .fetch_all(&mut *tx)
    .await?;
    for provider in providers {
        if enabled.contains(provider.as_str()) {
            continue;
        }
        let revoked = sqlx::query(
            "UPDATE api_tokens SET revoked_at = unixepoch() \
             WHERE auth_origin = 'oidc' AND oidc_provider_id = ? AND revoked_at IS NULL",
        )
        .bind(&provider)
        .execute(&mut *tx)
        .await?;
        if revoked.rows_affected() > 0 {
            sqlx::query(
                "INSERT INTO auth_audit_events(action, provider_id, created_at) \
                 VALUES ('oidc_provider_tokens_revoked', ?, unixepoch())",
            )
            .bind(&provider)
            .execute(&mut *tx)
            .await?;
        }
    }
    tx.commit().await?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::{ConfigurationError, RenameReport, reconcile, rename_providers};
    use sqlx::SqlitePool;

    async fn fixture(password_enabled: bool) -> (SqlitePool, i64) {
        let pool = crate::db::connect("sqlite::memory:").await.unwrap();
        let user = crate::db::create_user(
            &pool,
            "provider-policy@example.test",
            "provider-policy-password".into(),
        )
        .await
        .unwrap();
        sqlx::query("UPDATE users SET password_enabled = ? WHERE id = ?")
            .bind(password_enabled)
            .bind(user)
            .execute(&pool)
            .await
            .unwrap();
        let identity = sqlx::query("INSERT INTO oidc_identities(user_id, provider_id, issuer, subject, linked_at) VALUES (?, 'authelia', 'https://issuer.example.test/', 'opaque-test-subject', unixepoch())")
            .bind(user).execute(&pool).await.unwrap().last_insert_rowid();
        for purpose in ["api", "browser"] {
            sqlx::query("INSERT INTO api_tokens(user_id, name, token_hash, created_at, expires_at, purpose, auth_origin, oidc_identity_id, oidc_provider_id) VALUES (?, 'provider policy fixture', ?, unixepoch(), unixepoch()+3600, ?, 'oidc', ?, 'authelia')")
                .bind(user).bind(format!("provider-policy-{purpose}-hash")).bind(purpose).bind(identity).execute(&pool).await.unwrap();
        }
        sqlx::query("INSERT INTO api_tokens(user_id, name, token_hash, created_at) VALUES (?, 'local fixture', 'provider-policy-local-hash', unixepoch())")
            .bind(user).execute(&pool).await.unwrap();
        (pool, user)
    }

    #[tokio::test]
    async fn configured_provider_outage_does_not_revoke_and_final_method_removal_rolls_back() {
        let (pool, _) = fixture(false).await;
        reconcile(&pool, &["authelia".to_owned()]).await.unwrap();
        assert!(matches!(
            reconcile(&pool, &[]).await,
            Err(ConfigurationError::LastLoginMethod)
        ));
        let revoked: i64 =
            sqlx::query_scalar("SELECT count(*) FROM api_tokens WHERE revoked_at IS NOT NULL")
                .fetch_one(&pool)
                .await
                .unwrap();
        assert_eq!(revoked, 0);
    }

    #[tokio::test]
    async fn explicit_provider_removal_revokes_only_its_credentials() {
        let (pool, user) = fixture(true).await;
        reconcile(&pool, &[]).await.unwrap();
        let counts: (i64, i64) = sqlx::query_as("SELECT sum(auth_origin = 'oidc' AND revoked_at IS NOT NULL), sum(auth_origin = 'local' AND revoked_at IS NOT NULL) FROM api_tokens WHERE user_id = ?")
            .bind(user).fetch_one(&pool).await.unwrap();
        assert_eq!(counts, (2, 0));
        let events: i64 = sqlx::query_scalar(
            "SELECT count(*) FROM auth_audit_events WHERE action = 'oidc_provider_tokens_revoked'",
        )
        .fetch_one(&pool)
        .await
        .unwrap();
        assert_eq!(events, 1);
    }

    async fn token_state(pool: &SqlitePool) -> (i64, i64) {
        sqlx::query_as(
            "SELECT count(*), coalesce(sum(revoked_at IS NOT NULL), 0) FROM api_tokens \
             WHERE auth_origin = 'oidc'",
        )
        .fetch_one(pool)
        .await
        .unwrap()
    }

    #[tokio::test]
    async fn rename_keeps_link_and_tokens_and_reconcile_revokes_nothing() {
        // Password disabled: the identity is the only login method.
        let (pool, user) = fixture(false).await;
        let report = rename_providers(&pool, &["authelia".to_owned()], "kanidm")
            .await
            .unwrap();
        assert_eq!(
            report,
            RenameReport {
                identities: 1,
                tokens: 2,
                proofs: 0
            }
        );
        let linked: (String, String) =
            sqlx::query_as("SELECT provider_id, subject FROM oidc_identities WHERE user_id = ?")
                .bind(user)
                .fetch_one(&pool)
                .await
                .unwrap();
        assert_eq!(linked, ("kanidm".into(), "opaque-test-subject".into()));
        let providers: Vec<String> = sqlx::query_scalar(
            "SELECT DISTINCT oidc_provider_id FROM api_tokens WHERE auth_origin = 'oidc'",
        )
        .fetch_all(&pool)
        .await
        .unwrap();
        assert_eq!(providers, ["kanidm"]);

        reconcile(&pool, &["kanidm".to_owned()]).await.unwrap();
        assert_eq!(token_state(&pool).await, (2, 0));
        let events: i64 = sqlx::query_scalar(
            "SELECT count(*) FROM auth_audit_events WHERE action = 'oidc_provider_tokens_revoked'",
        )
        .fetch_one(&pool)
        .await
        .unwrap();
        assert_eq!(events, 0);

        // Idempotent: a second run (setting left in place) changes nothing.
        let again = rename_providers(&pool, &["authelia".to_owned()], "kanidm")
            .await
            .unwrap();
        assert_eq!(again, RenameReport::default());
        assert_eq!(token_state(&pool).await, (2, 0));
    }

    #[tokio::test]
    async fn without_previous_ids_a_changed_provider_id_behaves_as_before() {
        let (pool, _) = fixture(true).await;
        let report = rename_providers(&pool, &[], "kanidm").await.unwrap();
        assert_eq!(report, RenameReport::default());
        reconcile(&pool, &["kanidm".to_owned()]).await.unwrap();
        assert_eq!(token_state(&pool).await, (2, 2));

        // And with the final login method tied to the old id, startup stops.
        let (pool, _) = fixture(false).await;
        assert!(matches!(
            reconcile(&pool, &["kanidm".to_owned()]).await,
            Err(ConfigurationError::LastLoginMethod)
        ));
        assert_eq!(token_state(&pool).await, (2, 0));
    }
}
