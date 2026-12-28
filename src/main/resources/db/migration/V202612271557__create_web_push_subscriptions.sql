CREATE TABLE web_push_subscriptions (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    endpoint        VARCHAR(2048) NOT NULL,
    endpoint_key    VARCHAR(2048) NOT NULL UNIQUE,
    p256dh          VARCHAR(87) NOT NULL,
    auth            VARCHAR(22) NOT NULL,
    expiration_time TIMESTAMPTZ,
    version         BIGINT NOT NULL DEFAULT 1 CHECK (version > 0)
);

CREATE INDEX idx_web_push_subscriptions_user_id ON web_push_subscriptions(user_id);
