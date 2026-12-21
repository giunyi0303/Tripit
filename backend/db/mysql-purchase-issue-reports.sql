-- Apply to the TripIt schema selected by the connection.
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

CREATE TABLE IF NOT EXISTS purchase_issue_evidence (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BIGINT NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    contents MEDIUMBLOB NOT NULL,
    INDEX idx_purchase_issue_evidence_request (request_id, id),
    FOREIGN KEY (request_id) REFERENCES purchase_issue_reports(request_id) ON DELETE CASCADE
);
