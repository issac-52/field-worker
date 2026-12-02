CREATE TABLE photo_history (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    action TEXT NOT NULL CHECK (action IN ('ADD', 'REPLACE', 'DELETE')),
    site_id BIGINT NOT NULL,
    consumer_number TEXT,
    photo_id BIGINT NOT NULL,
    slot TEXT NOT NULL,
    actor_id BIGINT NOT NULL,
    actor_name TEXT NOT NULL
);
