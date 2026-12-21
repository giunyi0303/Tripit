CREATE DATABASE IF NOT EXISTS tripit CHARACTER SET utf8mb4;
USE tripit;

CREATE TABLE IF NOT EXISTS members (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    login_id VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    email VARCHAR(254) NOT NULL UNIQUE,
    nickname VARCHAR(50) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    member_role VARCHAR(20) NOT NULL DEFAULT 'USER',
    created_at DATETIME(6) NOT NULL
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
    version INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_products_seller FOREIGN KEY (seller_id) REFERENCES members(id),
    INDEX idx_products_home (status, created_at, id)
);
