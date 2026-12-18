CREATE TABLE thread_messages (
    id BIGSERIAL PRIMARY KEY,
    group_id BIGINT NOT NULL REFERENCES work_groups(id) ON DELETE CASCADE,
    target_type VARCHAR(20) NOT NULL CHECK (target_type IN ('RESOURCE', 'TASK')),
    target_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL REFERENCES users(id),
    content TEXT NOT NULL CHECK (btrim(content) <> ''),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_thread_messages_thread_created
    ON thread_messages (group_id, target_type, target_id, created_at, id);
