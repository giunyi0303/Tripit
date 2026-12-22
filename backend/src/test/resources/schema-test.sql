-- backend/db의 members, products, ai_call_logs, courses와 같은 컬럼 정의 (H2용)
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
    version INT NOT NULL DEFAULT 0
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

CREATE TABLE IF NOT EXISTS courses (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    title VARCHAR(150) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    people INT NOT NULL,
    budget INT NOT NULL,
    total_price INT NOT NULL,
    score DECIMAL(8, 4),
    reason TEXT,
    fallback BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (member_id) REFERENCES members(id)
);

CREATE TABLE IF NOT EXISTS course_items (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    day_no INT NOT NULL,
    seq INT NOT NULL,
    price_snapshot INT NOT NULL,
    product_version INT NOT NULL,
    UNIQUE (course_id, day_no, seq),
    FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    FOREIGN KEY (product_id) REFERENCES products(id)
);

CREATE TABLE IF NOT EXISTS course_fillers (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    content_id VARCHAR(64) NOT NULL,
    content_type VARCHAR(32) NOT NULL,
    title VARCHAR(255) NOT NULL,
    lat DECIMAL(9, 6),
    lng DECIMAL(9, 6),
    day_no INT NOT NULL,
    seq INT NOT NULL,
    UNIQUE (course_id, day_no, seq),
    FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS purchase_requests (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    buyer_id BIGINT NOT NULL,
    seller_id BIGINT NOT NULL,
    price_snapshot INT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'REQUESTED',
    active_buyer_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN status IN ('REQUESTED', 'ACCEPTED', 'PAID', 'TRANSFERRED') THEN buyer_id END
    ),
    reservation_expires_at DATETIME(6) NULL,
    transfer_due_at DATETIME(6) NULL,
    transferred_at DATETIME(6) NULL,
    completed_at DATETIME(6) NULL,
    transfer_reminded_at DATETIME(6) NULL,
    cancellation_requested_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,

    CONSTRAINT fk_purchase_requests_product
        FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT fk_purchase_requests_buyer
        FOREIGN KEY (buyer_id) REFERENCES members(id),
    CONSTRAINT fk_purchase_requests_seller
        FOREIGN KEY (seller_id) REFERENCES members(id),
    CONSTRAINT uq_purchase_requests_active_product_buyer
        UNIQUE (product_id, active_buyer_id),
    CONSTRAINT chk_purchase_requests_participants
        CHECK (buyer_id <> seller_id),
    CONSTRAINT chk_purchase_requests_price
        CHECK (price_snapshot > 0),
    CONSTRAINT chk_purchase_requests_status
        CHECK (status IN (
            'REQUESTED', 'ACCEPTED', 'PAID', 'TRANSFERRED', 'COMPLETED',
            'REJECTED', 'CANCELED', 'EXPIRED', 'SOLD_TO_OTHER'
        )),

    INDEX idx_purchase_requests_product_buyer (product_id, buyer_id, id),
    INDEX idx_purchase_requests_buyer (buyer_id, created_at, id),
    INDEX idx_purchase_requests_seller (seller_id, created_at, id),
    INDEX idx_purchase_transfer_reminder (status, transfer_reminded_at, transfer_due_at, id)
);

CREATE TABLE IF NOT EXISTS purchase_issue_reports (
    request_id BIGINT NOT NULL PRIMARY KEY,
    reason VARCHAR(24) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED',
    created_at DATETIME(6) NOT NULL,
    decision_reason VARCHAR(500) NULL,
    seller_response VARCHAR(1000) NULL,
    CONSTRAINT fk_purchase_issue_reports_request
        FOREIGN KEY (request_id) REFERENCES purchase_requests(id),
    CONSTRAINT chk_purchase_issue_reports_reason
        CHECK (reason IN ('INVALID_RESERVATION', 'ALREADY_USED', 'DIFFERENT_TERMS', 'OTHER'))
);

CREATE TABLE IF NOT EXISTS purchase_issue_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BIGINT NOT NULL,
    action VARCHAR(24) NOT NULL,
    previous_status VARCHAR(20) NULL,
    status VARCHAR(20) NULL,
    reason VARCHAR(500) NULL,
    amount INT NULL,
    actor_login_id VARCHAR(50) NULL,
    actor_nickname VARCHAR(50) NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_purchase_issue_history_request (request_id, id),
    FOREIGN KEY (request_id) REFERENCES purchase_issue_reports(request_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS purchase_issue_penalties (
    request_id BIGINT NOT NULL PRIMARY KEY,
    points INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    reversed_reason VARCHAR(500) NULL,
    reversed_by BIGINT NULL,
    reversed_at DATETIME(6) NULL,
    FOREIGN KEY (request_id) REFERENCES purchase_issue_reports(request_id) ON DELETE CASCADE,
    FOREIGN KEY (reversed_by) REFERENCES members(id)
);

CREATE TABLE IF NOT EXISTS product_evidence_reviews (
    product_id BIGINT NOT NULL PRIMARY KEY,
    evidence_reference VARCHAR(150) NOT NULL,
    usage_date DATE NOT NULL,
    people INT NOT NULL,
    transfer_method VARCHAR(300) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    submitted_at DATETIME(6) NOT NULL,
    reviewer_id BIGINT NULL,
    reviewed_at DATETIME(6) NULL,
    review_reason VARCHAR(500) NULL,

    CONSTRAINT fk_product_evidence_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT fk_product_evidence_reviewer FOREIGN KEY (reviewer_id) REFERENCES members(id),
    CONSTRAINT chk_product_evidence_fields CHECK (
        CHAR_LENGTH(TRIM(evidence_reference)) > 0 AND people > 0
        AND CHAR_LENGTH(TRIM(transfer_method)) > 0
    ),
    CONSTRAINT chk_product_evidence_review CHECK (
        (status = 'PENDING' AND reviewer_id IS NULL AND reviewed_at IS NULL AND review_reason IS NULL)
        OR (status = 'APPROVED' AND reviewer_id IS NOT NULL AND reviewed_at IS NOT NULL)
        OR (status IN ('NEEDS_CHANGES', 'REJECTED') AND reviewer_id IS NOT NULL
            AND reviewed_at IS NOT NULL AND review_reason IS NOT NULL
            AND CHAR_LENGTH(TRIM(review_reason)) > 0)
    ),
    INDEX idx_product_evidence_queue (status, submitted_at)
);

CREATE TABLE IF NOT EXISTS notifications (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    type VARCHAR(30) NOT NULL,
    title VARCHAR(150) NOT NULL,
    body VARCHAR(500),
    product_id BIGINT,
    chat_room_id BIGINT,
    course_id BIGINT,
    created_at DATETIME(6) NOT NULL,
    read_at DATETIME(6),
    INDEX idx_notifications_inbox (member_id, read_at, created_at, id),
    FOREIGN KEY (member_id) REFERENCES members(id),
    FOREIGN KEY (product_id) REFERENCES products(id),
    FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE SET NULL
);

CREATE TABLE IF NOT EXISTS purchase_payments (
    request_id BIGINT NOT NULL PRIMARY KEY,
    order_id VARCHAR(64) NOT NULL UNIQUE,
    amount INT NOT NULL CHECK (amount > 0),
    payment_key VARCHAR(200) NULL UNIQUE,
    approved_at DATETIME(6) NULL,
    FOREIGN KEY (request_id) REFERENCES purchase_requests(id)
);

CREATE TABLE IF NOT EXISTS purchase_transfers (
    request_id BIGINT NOT NULL PRIMARY KEY,
    transfer_details VARCHAR(1000) NOT NULL,
    CONSTRAINT fk_purchase_transfers_request
        FOREIGN KEY (request_id) REFERENCES purchase_requests(id)
);

CREATE TABLE IF NOT EXISTS electronic_tickets (
    product_id BIGINT NOT NULL PRIMARY KEY,
    contents BLOB NOT NULL,
    media_type VARCHAR(32) NOT NULL DEFAULT 'application/pdf',
    CONSTRAINT fk_electronic_tickets_product
        FOREIGN KEY (product_id) REFERENCES products(id)
);

CREATE TABLE IF NOT EXISTS course_alerts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    conditions_json VARCHAR(2000) NOT NULL,
    region VARCHAR(30) NULL,
    summary VARCHAR(200) NOT NULL,
    expires_on DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (member_id) REFERENCES members(id)
);
CREATE TABLE IF NOT EXISTS course_alert_hits (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    alert_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    notification_id BIGINT NOT NULL,
    check_ms INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    hidden_at DATETIME(6),
    UNIQUE (alert_id, product_id),
    FOREIGN KEY (alert_id) REFERENCES course_alerts(id) ON DELETE CASCADE,
    FOREIGN KEY (product_id) REFERENCES products(id),
    FOREIGN KEY (notification_id) REFERENCES notifications(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS course_alert_runs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    alerts_checked INT NOT NULL,
    matched INT NOT NULL,
    elapsed_ms INT NOT NULL,
    created_at DATETIME(6) NOT NULL
);

CREATE TABLE IF NOT EXISTS product_tags (
    product_id BIGINT NOT NULL PRIMARY KEY,
    tags VARCHAR(300) NOT NULL,
    rule_version INT NOT NULL,
    tagged_at DATETIME(6) NOT NULL,
    FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS purchase_issue_evidence (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BIGINT NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    contents BLOB NOT NULL,
    INDEX idx_purchase_issue_evidence_request (request_id, id),
    FOREIGN KEY (request_id) REFERENCES purchase_issue_reports(request_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS hidden_purchase_requests (
    request_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    hidden_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (request_id, member_id),
    FOREIGN KEY (request_id) REFERENCES purchase_requests(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id)
);

CREATE TABLE IF NOT EXISTS chat_rooms (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    buyer_id BIGINT NOT NULL,
    seller_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE (product_id, buyer_id),
    CHECK (buyer_id <> seller_id),
    FOREIGN KEY (product_id) REFERENCES products(id),
    FOREIGN KEY (buyer_id) REFERENCES members(id),
    FOREIGN KEY (seller_id) REFERENCES members(id)
);

CREATE TABLE IF NOT EXISTS chat_messages (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    room_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    body VARCHAR(1000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    read_at DATETIME(6),
    INDEX idx_chat_messages_room (room_id, id),
    FOREIGN KEY (room_id) REFERENCES chat_rooms(id),
    FOREIGN KEY (sender_id) REFERENCES members(id)
);

CREATE TABLE IF NOT EXISTS chat_room_departures (
    room_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    PRIMARY KEY (room_id, member_id),
    FOREIGN KEY (room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id)
);

CREATE TABLE IF NOT EXISTS chat_room_read_cutoffs (
    room_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    through_message_id BIGINT NOT NULL,
    PRIMARY KEY (room_id, member_id),
    FOREIGN KEY (room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id)
);
