//! Migration 0041: resource deletion removes `access_events` by (entity_type, entity_id); the
//! primary key starts with `user_id`, so without an index every delete scanned the table.

use sqlx::Row;
use stricknani_server::db::connect;

#[tokio::test]
async fn deleting_by_entity_uses_the_entity_index() {
    let pool = connect("sqlite::memory:").await.unwrap();
    let columns: Vec<String> = sqlx::query_scalar(
        "SELECT name FROM pragma_index_info('access_events_entity') ORDER BY seqno",
    )
    .fetch_all(&pool)
    .await
    .unwrap();
    assert_eq!(columns, ["entity_type", "entity_id"]);

    let rows = sqlx::query(
        "EXPLAIN QUERY PLAN \
         DELETE FROM access_events WHERE entity_type = 'project' AND entity_id = 1",
    )
    .fetch_all(&pool)
    .await
    .unwrap();
    let details = rows
        .iter()
        .map(|row| row.get::<String, _>("detail"))
        .collect::<Vec<_>>()
        .join(" | ");
    assert!(
        details.contains("access_events_entity"),
        "the delete should use the index: {details}"
    );
}
