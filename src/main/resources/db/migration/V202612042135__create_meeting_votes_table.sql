-- Phân hệ 4: Bình chọn khung giờ họp (#28, FR-19, UC14).

CREATE TABLE meeting_votes (
    id         BIGSERIAL   PRIMARY KEY,
    slot_id    BIGINT      NOT NULL REFERENCES meeting_time_slots (id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_meeting_votes_slot_user
        UNIQUE (slot_id, user_id)
);

CREATE INDEX idx_meeting_votes_user_id
    ON meeting_votes (user_id);
