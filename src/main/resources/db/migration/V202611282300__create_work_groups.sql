-- Nhóm làm việc và thành viên nhóm (issue #11, UC03). Bảng nhóm không đặt tên "groups" vì GROUP là từ khóa SQL.

CREATE TABLE work_groups (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW()
);

-- Xóa nhóm thì xóa luôn các dòng thành viên của nhóm. Khóa ngoại tới users giữ mặc định (chặn xóa người dùng
-- còn thuộc nhóm), vì chưa có tính năng xóa tài khoản để quyết định nhóm của người đó xử lý thế nào.
CREATE TABLE group_members (
    id        BIGSERIAL   PRIMARY KEY,
    group_id  BIGINT      NOT NULL REFERENCES work_groups (id) ON DELETE CASCADE,
    user_id   BIGINT      NOT NULL REFERENCES users (id),
    role      VARCHAR(20) NOT NULL CHECK (role IN ('LEADER', 'MEMBER')),
    joined_at TIMESTAMP   NOT NULL DEFAULT NOW(),
    CONSTRAINT group_members_group_user_key UNIQUE (group_id, user_id)
);

-- Tra "các nhóm của tôi" theo user_id. Tra theo group_id đã có chỉ mục của ràng buộc UNIQUE ở trên.
CREATE INDEX group_members_user_id_idx ON group_members (user_id);
