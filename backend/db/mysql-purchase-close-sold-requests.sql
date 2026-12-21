-- Apply to the TripIt schema selected by the connection.
ALTER TABLE purchase_requests
    DROP CHECK chk_purchase_requests_status,
    ADD CONSTRAINT chk_purchase_requests_status CHECK (status IN (
        'REQUESTED', 'ACCEPTED', 'PAID', 'TRANSFERRED', 'COMPLETED',
        'REJECTED', 'CANCELED', 'EXPIRED', 'SOLD_TO_OTHER'
    ));

UPDATE purchase_requests pr
JOIN products p ON p.id = pr.product_id
SET pr.status = 'SOLD_TO_OTHER', pr.updated_at = UTC_TIMESTAMP(6)
WHERE pr.status = 'REQUESTED' AND p.status = 'SOLD';
