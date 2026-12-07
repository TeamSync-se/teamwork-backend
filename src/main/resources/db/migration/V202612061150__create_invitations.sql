-- Lời mời vào nhóm (issue #13, FR-05, UC04, UC05), theo PA03 mục 4.2.4.
-- Người được mời được xác định bằng email, không phải khóa ngoại tới users, để sau này (#34) mời được cả người
-- chưa có tài khoản. Cột expires_at (hạn xác nhận) và hai trạng thái REVOKED, EXPIRED do issue #35 dùng tới.
-- Xóa nhóm thì xóa luôn lời mời của nhóm. Khóa ngoại tới users giữ mặc định (chặn xóa người đã gửi lời mời).

CREATE TABLE invitations (
    id            BIGSERIAL    PRIMARY KEY,
    group_id      BIGINT       NOT NULL CONSTRAINT invitations_group_id_fkey REFERENCES work_groups (id) ON DELETE CASCADE,
    inviter_id    BIGINT       NOT NULL CONSTRAINT invitations_inviter_id_fkey REFERENCES users (id),
    invitee_email VARCHAR(255) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'MEMBER'
                  CONSTRAINT invitations_role_check CHECK (role IN ('LEADER', 'MEMBER')),
    status        VARCHAR(20)  NOT NULL DEFAULT 'PENDING'
                  CONSTRAINT invitations_status_check
                  CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'REVOKED', 'EXPIRED')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Một email có tối đa một lời mời đang chờ trong mỗi nhóm; lời mời đã xử lý không chặn việc mời lại.
CREATE UNIQUE INDEX invitations_group_invitee_pending_key ON invitations (group_id, invitee_email)
    WHERE status = 'PENDING';

-- Tra lời mời của người đang đăng nhập (UC05 bước 1).
CREATE INDEX invitations_invitee_email_status_idx ON invitations (invitee_email, status);
