-- Khóa tham chiếu tệp ảnh đại diện trên R2 (NULL khi chưa có ảnh, không phải URL công khai).
-- Cột này chưa có trong PA03, bổ sung cho FR-03 (#69).
ALTER TABLE users ADD COLUMN avatar_key VARCHAR(500);
