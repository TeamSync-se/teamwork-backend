-- Hạn xác nhận của lời mời (issue #35, UC05 kịch bản 2a), theo PA03 mục 4.2.4: cột expires_at mà #13 đã hoãn.
-- Lời mời mới lấy hạn từ cấu hình backend (INVITATION_TTL). Lời mời đã có trước migration này được gán hạn 7 ngày kể
-- từ lúc gửi, bằng giá trị mặc định của INVITATION_TTL. Lời mời PENDING vì thế mà đã quá hạn thì giữ nguyên trạng
-- thái: backend đổi sang EXPIRED khi đọc tới, như mọi lời mời khác.

ALTER TABLE invitations ADD COLUMN expires_at TIMESTAMPTZ;

UPDATE invitations SET expires_at = created_at + INTERVAL '7 days';

ALTER TABLE invitations
    ALTER COLUMN expires_at SET NOT NULL,
    ADD CONSTRAINT invitations_expires_at_check CHECK (expires_at > created_at);
