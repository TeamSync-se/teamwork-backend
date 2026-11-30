-- Nhiệm vụ của nhóm làm việc (issue #20, FR-12, UC10).
-- Xóa nhóm thì xóa luôn các nhiệm vụ thuộc nhóm. Khóa ngoại tới users giữ mặc định (chặn xóa người dùng
-- đang được tham chiếu), đồng thời bảo toàn lịch sử người phụ trách và người tạo khi thành viên rời nhóm (#14).

CREATE TABLE tasks (
    id          BIGSERIAL    PRIMARY KEY,
    group_id    BIGINT       NOT NULL CONSTRAINT tasks_group_id_fkey REFERENCES work_groups (id) ON DELETE CASCADE,
    title       VARCHAR(255) NOT NULL CONSTRAINT tasks_title_not_blank_check CHECK (btrim(title) <> ''),
    description TEXT,
    due_date    DATE         NOT NULL,
    status      VARCHAR(20)  NOT NULL DEFAULT 'TODO' CONSTRAINT tasks_status_check CHECK (status IN ('TODO', 'IN_PROGRESS', 'DONE')),
    assignee_id BIGINT       NOT NULL CONSTRAINT tasks_assignee_id_fkey REFERENCES users (id),
    creator_id  BIGINT       NOT NULL CONSTRAINT tasks_creator_id_fkey REFERENCES users (id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Danh sách nhiệm vụ của nhóm và lọc theo trạng thái (#23).
CREATE INDEX tasks_group_id_status_idx ON tasks (group_id, status);

-- Lọc theo người phụ trách (#23), bộ định thời nhắc hạn (#26) và dashboard (#32).
CREATE INDEX tasks_assignee_id_idx ON tasks (assignee_id);
