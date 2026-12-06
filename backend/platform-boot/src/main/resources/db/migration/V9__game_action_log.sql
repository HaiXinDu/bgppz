-- 完整对局流水：叫分也进入 play_record，便于逐步复盘
ALTER TABLE play_record
    ADD COLUMN bid_score INT NULL COMMENT 'play_type=BID 时的叫分' AFTER is_pass;

ALTER TABLE play_record
    ADD COLUMN action_source VARCHAR(16) NOT NULL DEFAULT 'HUMAN' COMMENT 'HUMAN/BOT/TIMEOUT' AFTER bid_score;

CREATE INDEX idx_play_hand_time ON play_record (hand_id, created_at);

