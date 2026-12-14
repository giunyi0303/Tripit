-- backend/db의 members, products, ai_call_logs와 같은 컬럼 정의 (H2용)
CREATE TABLE IF NOT EXISTS members (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    login_id VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    email VARCHAR(254) NOT NULL UNIQUE,
    nickname VARCHAR(50) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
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
    version INT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS ai_call_logs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id VARCHAR(64) NOT NULL,
    member_id BIGINT NOT NULL,
    call_type VARCHAR(20) NOT NULL,
    prompt_version VARCHAR(64) NOT NULL,
    model VARCHAR(100) NOT NULL,
    input_tokens INT,
    output_tokens INT,
    latency_ms INT NOT NULL,
    success BOOLEAN NOT NULL,
    validation_error VARCHAR(500),
    fallback BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (member_id) REFERENCES members(id)
);
