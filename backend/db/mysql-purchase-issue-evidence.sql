CREATE TABLE IF NOT EXISTS purchase_issue_evidence (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BIGINT NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    contents MEDIUMBLOB NOT NULL,
    INDEX idx_purchase_issue_evidence_request (request_id, id),
    FOREIGN KEY (request_id) REFERENCES purchase_issue_reports(request_id) ON DELETE CASCADE
);
