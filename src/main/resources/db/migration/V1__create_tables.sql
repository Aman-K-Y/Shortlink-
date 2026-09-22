-- V1: Create url_mapping and app_user tables

CREATE TABLE IF NOT EXISTS app_user (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at    TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS url_mapping (
    id           BIGSERIAL PRIMARY KEY,
    original_url VARCHAR(2048) NOT NULL,
    short_code   VARCHAR(20)   NOT NULL UNIQUE,
    created_at   TIMESTAMP     NOT NULL DEFAULT NOW(),
    expiry_date  TIMESTAMP,
    click_count  BIGINT        NOT NULL DEFAULT 0,
    user_id      BIGINT        REFERENCES app_user(id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_url_mapping_short_code ON url_mapping(short_code);
CREATE INDEX IF NOT EXISTS idx_url_mapping_user_id    ON url_mapping(user_id);
