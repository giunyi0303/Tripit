CREATE DATABASE IF NOT EXISTS tripit CHARACTER SET utf8mb4;
USE tripit;

CREATE TABLE IF NOT EXISTS members (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    login_id VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NULL,
    email VARCHAR(254) NULL UNIQUE,
    nickname VARCHAR(50) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    member_role VARCHAR(20) NOT NULL DEFAULT 'USER',
    trading_restricted BOOLEAN NOT NULL DEFAULT FALSE,
    restriction_version INT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL
);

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


CREATE TABLE IF NOT EXISTS posts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    author_name VARCHAR(50) NOT NULL,
    created_at DATETIME(6) NOT NULL
);

CREATE TABLE IF NOT EXISTS products (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    type VARCHAR(20) NOT NULL,
    delivery_method VARCHAR(20) NULL,
    region VARCHAR(30) NULL,
    region_name VARCHAR(50) NULL,
    price INT NOT NULL,
    original_price INT,
    thumbnail_url VARCHAR(500),
    usage_start_at DATETIME(6) NOT NULL,
    usage_end_at DATETIME(6) NOT NULL,
    capacity INT NOT NULL,
    latitude DECIMAL(9, 6) NULL,
    longitude DECIMAL(9, 6) NULL,
    status VARCHAR(20) NOT NULL,
    sale_ends_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    seller_id BIGINT NULL,
    admin_stopped BOOLEAN NOT NULL DEFAULT FALSE,
    version INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_products_seller FOREIGN KEY (seller_id) REFERENCES members(id),
    INDEX idx_products_home (status, created_at, id)
);

CREATE TABLE IF NOT EXISTS admin_moderation_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NULL,
    member_id BIGINT NULL,
    action VARCHAR(24) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    actor_login_id VARCHAR(50) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_admin_events_product (product_id, id),
    INDEX idx_admin_events_member (member_id, id),
    FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id) ON DELETE CASCADE
);
