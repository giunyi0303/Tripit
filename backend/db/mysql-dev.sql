CREATE DATABASE IF NOT EXISTS tripit CHARACTER SET utf8mb4;
USE tripit;

CREATE TABLE IF NOT EXISTS members (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    login_id VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    email VARCHAR(254) NOT NULL UNIQUE,
    nickname VARCHAR(50) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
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

-- 모든 시각은 UTC로 저장한다. 샘플 ID가 이미 있으면 기존 값을 유지한다.
INSERT INTO products (
    id, title, type, region, region_name, price, original_price, thumbnail_url,
    usage_start_at, usage_end_at, capacity, latitude, longitude,
    status, sale_ends_at, created_at
)
VALUES
    (101, '강릉 오션뷰 숙소 1박', 'STAY', 'GANGNEUNG', '강릉', 85000, 180000, NULL,
     '2026-12-19 06:00:00', '2026-12-20 02:00:00', 2, 37.898700, 128.829500,
     'ON_SALE', '2026-12-19 03:00:00', '2026-12-10 02:00:00'),
    (102, '강릉 바다 체험 2인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 28000, 40000, NULL,
     '2026-12-20 04:00:00', '2026-12-20 05:00:00', 2, 37.805000, 128.909000,
     'ON_SALE', '2026-12-20 01:00:00', '2026-12-10 03:00:00'),
    (103, '부산 해운대 호텔 1박', 'STAY', 'BUSAN', '부산', 110000, 200000, NULL,
     '2026-12-21 06:00:00', '2026-12-22 02:00:00', 2, 35.158700, 129.160400,
     'ON_SALE', '2026-12-21 03:00:00', '2026-12-10 04:00:00')
ON DUPLICATE KEY UPDATE id = products.id;
