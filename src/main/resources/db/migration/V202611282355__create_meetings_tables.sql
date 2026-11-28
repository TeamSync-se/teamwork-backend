-- Phân hệ 4: Tạo cuộc họp và đề xuất khung giờ (#27, FR-17, FR-18, UC13).
-- Lưu ý: Khóa ngoại REFERENCES work_groups (id) ON DELETE CASCADE sẽ được gắn vào meetings.group_id ngay khi
-- issue #11 (V202611282300__create_work_groups.sql) merge vào main.

CREATE TABLE meetings (
    id                BIGSERIAL    PRIMARY KEY,
    group_id          BIGINT       NOT NULL,
    creator_id        BIGINT       NOT NULL REFERENCES users (id),
    title             VARCHAR(200) NOT NULL,
    description       TEXT,
    external_link     VARCHAR(500),
    status            VARCHAR(20)  NOT NULL DEFAULT 'VOTING',
    confirmed_slot_id BIGINT,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_meetings_status
        CHECK (status IN ('VOTING', 'CONFIRMED')),
    CONSTRAINT chk_meetings_confirmed_slot
        CHECK (
            (status = 'VOTING' AND confirmed_slot_id IS NULL)
            OR (status = 'CONFIRMED' AND confirmed_slot_id IS NOT NULL)
        )
);

CREATE TABLE meeting_participants (
    id         BIGSERIAL PRIMARY KEY,
    meeting_id BIGINT    NOT NULL REFERENCES meetings (id) ON DELETE CASCADE,
    user_id    BIGINT    NOT NULL REFERENCES users (id),
    CONSTRAINT uq_meeting_participants_meeting_user
        UNIQUE (meeting_id, user_id)
);

CREATE TABLE meeting_time_slots (
    id         BIGSERIAL   PRIMARY KEY,
    meeting_id BIGINT      NOT NULL REFERENCES meetings (id) ON DELETE CASCADE,
    start_time TIMESTAMPTZ NOT NULL,
    end_time   TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_meeting_time_slots_range
        CHECK (end_time > start_time),
    CONSTRAINT uq_meeting_time_slots_meeting_range
        UNIQUE (meeting_id, start_time, end_time),
    CONSTRAINT uq_meeting_time_slots_id_meeting
        UNIQUE (id, meeting_id)
);

ALTER TABLE meetings
    ADD CONSTRAINT fk_meetings_confirmed_slot
    FOREIGN KEY (confirmed_slot_id, id)
    REFERENCES meeting_time_slots (id, meeting_id)
    DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX idx_meetings_group_status
    ON meetings (group_id, status);

CREATE INDEX idx_meeting_participants_user_id
    ON meeting_participants (user_id);
