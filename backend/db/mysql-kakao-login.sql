-- Run against the application's existing schema. Existing local accounts are preserved.
ALTER TABLE members MODIFY COLUMN password_hash VARCHAR(255) NULL;
ALTER TABLE members MODIFY COLUMN email VARCHAR(254) NULL;

CREATE TABLE IF NOT EXISTS member_oauth_accounts (
    provider VARCHAR(20) NOT NULL,
    provider_user_id VARCHAR(100) NOT NULL,
    member_id BIGINT NOT NULL,
    nickname_configured BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (provider, provider_user_id),
    UNIQUE KEY uq_member_oauth_provider (member_id, provider),
    CONSTRAINT fk_member_oauth_member FOREIGN KEY (member_id) REFERENCES members(id) ON DELETE CASCADE
);
