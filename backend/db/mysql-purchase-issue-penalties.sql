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

INSERT INTO purchase_issue_penalties (request_id, points, created_at)
SELECT i.request_id, CASE WHEN i.reason = 'DIFFERENT_TERMS' THEN 3 ELSE 5 END, UTC_TIMESTAMP(6)
FROM purchase_issue_reports i
WHERE i.status IN ('REFUND_APPROVED', 'REFUNDED')
  AND i.reason IN ('DIFFERENT_TERMS', 'INVALID_RESERVATION', 'ALREADY_USED')
  AND NOT EXISTS (SELECT 1 FROM purchase_issue_penalties p WHERE p.request_id = i.request_id);
