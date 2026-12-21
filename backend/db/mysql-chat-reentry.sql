CREATE TABLE IF NOT EXISTS chat_room_read_cutoffs (
    room_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    through_message_id BIGINT NOT NULL,
    PRIMARY KEY (room_id, member_id),
    FOREIGN KEY (room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id)
);

INSERT INTO chat_room_read_cutoffs (room_id, member_id, through_message_id)
SELECT departure.room_id, departure.member_id, COALESCE(MAX(message.id), 0)
FROM chat_room_departures departure
LEFT JOIN chat_messages message ON message.room_id = departure.room_id
GROUP BY departure.room_id, departure.member_id
ON DUPLICATE KEY UPDATE through_message_id = chat_room_read_cutoffs.through_message_id;
