-- Đánh dấu các bộ dữ liệu mẫu đã khởi tạo thành công (issue #33). Bảng này nằm ngoài PA03: cần một nơi ghi nhận riêng
-- để chạy lại không tạo bản sao và không phục hồi dữ liệu mẫu mà người dùng đã sửa hoặc xóa.
-- Không có khóa ngoại tới bảng khác, nên xóa dữ liệu mẫu không làm mất dấu. Migration chỉ tạo bảng; dòng đánh dấu do
-- DemoSeeder ghi trong cùng giao dịch với dữ liệu mẫu.

CREATE TABLE demo_seed_history (
    id           BIGSERIAL    PRIMARY KEY,
    seed_key     VARCHAR(100) NOT NULL CONSTRAINT demo_seed_history_seed_key_key UNIQUE,
    completed_at TIMESTAMPTZ  NOT NULL
);
