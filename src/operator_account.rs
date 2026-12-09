//! Operator CLI entry point for deleting an account.
//!
//! It reuses the account service behind the app's "Delete account", so the
//! account, everything it owns, its media files and its audit history go the
//! same way, and the last active administrator stays protected.

use sqlx::SqlitePool;

use crate::{
    account_service::{self, AccountError, DeleteProof},
    admin_service::{self, AdminError},
    db::AppState,
};

/// Disables the account with `email`: revokes its tokens and sessions, refuses the last active
/// administrator and records the change in the audit log with the system as the actor.
pub async fn disable_user(pool: &SqlitePool, email: &str) -> Result<(), &'static str> {
    admin_service::operator_disable_user(pool, email)
        .await
        .map_err(|error| match error {
            AdminError::Conflict => "cannot disable the last administrator",
            AdminError::NotFound => "unknown user",
            _ => "cannot disable user",
        })
}

/// Deletes the account with `email` (active or disabled) and all it owns.
pub async fn delete_user(state: &AppState, email: &str) -> Result<(), &'static str> {
    let email = email.trim().to_lowercase();
    let user_id = sqlx::query_scalar::<_, i64>("SELECT id FROM users WHERE email = ?")
        .bind(&email)
        .fetch_optional(&state.pool)
        .await
        .map_err(|_| "cannot look up user")?
        .ok_or("unknown user")?;
    account_service::delete_account(state, user_id, DeleteProof::Operator, &email)
        .await
        .map_err(|error| match error {
            AccountError::LastAdministrator => "cannot delete the last administrator",
            _ => "cannot delete user",
        })
}
