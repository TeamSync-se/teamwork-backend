CREATE TABLE notifications (
    id BIGSERIAL PRIMARY KEY,
    recipient_id BIGINT NOT NULL REFERENCES users(id),
    group_id BIGINT NOT NULL REFERENCES work_groups(id) ON DELETE CASCADE,
    type VARCHAR(50) NOT NULL,
    target_type VARCHAR(20) NOT NULL,
    target_id BIGINT NOT NULL,
    content TEXT NOT NULL CHECK (btrim(content) <> ''),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT notifications_type_check CHECK (type IN (
        'TASK_ASSIGNED', 'TASK_UPDATED', 'TASK_DEADLINE_SOON', 'MEETING_INVITED', 'MEETING_CONFIRMED')),
    CONSTRAINT notifications_target_type_check CHECK (target_type IN ('TASK', 'MEETING')),
    CONSTRAINT notifications_source_check CHECK (
        (target_type = 'TASK' AND type IN ('TASK_ASSIGNED', 'TASK_UPDATED', 'TASK_DEADLINE_SOON')) OR
        (target_type = 'MEETING' AND type IN ('MEETING_INVITED', 'MEETING_CONFIRMED'))),
    CONSTRAINT notifications_read_state_check CHECK (
        (is_read = FALSE AND read_at IS NULL) OR (is_read = TRUE AND read_at IS NOT NULL))
);

CREATE INDEX notifications_recipient_read_created_idx
    ON notifications (recipient_id, is_read, created_at DESC, id DESC);

CREATE UNIQUE INDEX notifications_deadline_recipient_task_idx
    ON notifications (recipient_id, target_type, target_id, type)
    WHERE type = 'TASK_DEADLINE_SOON';
