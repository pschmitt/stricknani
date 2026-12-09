//! Optional per-user quotas (`USER_MEDIA_QUOTA_MB`, `USER_ITEM_QUOTA`). Unset means unlimited.
//! Checks run on the creating transaction, so concurrent writers queue behind the write lock.

use sqlx::SqliteConnection;

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Quotas {
    /// Total stored media bytes per owner.
    pub media_bytes: Option<u64>,
    /// Live projects plus yarns per owner.
    pub items: Option<u64>,
}

impl Quotas {
    pub fn new(media_megabytes: Option<u64>, items: Option<u64>) -> Self {
        Self {
            media_bytes: media_megabytes.map(|megabytes| megabytes.saturating_mul(1024 * 1024)),
            items,
        }
    }
}

/// Whether the owner may create one more project or yarn.
pub(crate) async fn items_allowed(
    conn: &mut SqliteConnection,
    quotas: &Quotas,
    user_id: i64,
) -> Result<bool, sqlx::Error> {
    let Some(limit) = quotas.items else {
        return Ok(true);
    };
    let count = sqlx::query_scalar::<_, i64>(
        "SELECT (SELECT COUNT(*) FROM projects WHERE owner_id = ?1 AND deleted_at IS NULL) \
              + (SELECT COUNT(*) FROM yarns WHERE owner_id = ?1 AND deleted_at IS NULL)",
    )
    .bind(user_id)
    .fetch_one(conn)
    .await?;
    Ok((count.max(0) as u64) < limit)
}

/// Whether the owner may store `new_bytes` more of media.
pub(crate) async fn media_allowed(
    conn: &mut SqliteConnection,
    quotas: &Quotas,
    user_id: i64,
    new_bytes: i64,
) -> Result<bool, sqlx::Error> {
    let Some(limit) = quotas.media_bytes else {
        return Ok(true);
    };
    let used = sqlx::query_scalar::<_, i64>(
        "SELECT COALESCE(SUM(size_bytes), 0) FROM media_files WHERE owner_id = ?",
    )
    .bind(user_id)
    .fetch_one(conn)
    .await?;
    Ok((used.max(0) as u64).saturating_add(new_bytes.max(0) as u64) <= limit)
}
