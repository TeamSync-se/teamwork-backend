CREATE TABLE resources (
    id BIGSERIAL PRIMARY KEY,
    group_id BIGINT NOT NULL REFERENCES work_groups(id) ON DELETE CASCADE,
    uploader_id BIGINT NOT NULL REFERENCES users(id),
    file_name VARCHAR(255) NOT NULL,
    description VARCHAR(500),
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0),
    storage_key VARCHAR(500) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_resources_group_created ON resources (group_id, created_at);
