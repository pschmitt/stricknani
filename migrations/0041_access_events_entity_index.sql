-- Resource deletion triggers remove access_events by (entity_type, entity_id);
-- the primary key starts with user_id, so those deletes scanned the table.
CREATE INDEX IF NOT EXISTS access_events_entity
    ON access_events(entity_type, entity_id);
