CREATE TABLE IF NOT EXISTS chat_room_departures (
    room_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    PRIMARY KEY (room_id, member_id),
    FOREIGN KEY (room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id)
);

CREATE TABLE IF NOT EXISTS hidden_purchase_requests (
    request_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    hidden_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (request_id, member_id),
    FOREIGN KEY (request_id) REFERENCES purchase_requests(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id)
);
