ALTER TABLE game_hand
    ADD COLUMN game_mode VARCHAR(24) NOT NULL DEFAULT 'CLASSIC' COMMENT '斗地主模式: CLASSIC/NO_SHUFFLE' AFTER round_no;

ALTER TABLE game_table
    ADD COLUMN game_mode VARCHAR(24) NOT NULL DEFAULT 'CLASSIC' COMMENT '斗地主模式: CLASSIC/NO_SHUFFLE' AFTER base_score;

CREATE INDEX idx_game_hand_mode_started ON game_hand (game_mode, started_at);

UPDATE game_catalog
SET description = '支持经典模式与不洗牌模式，快速匹配、好友房与人机练习',
    updated_at  = NOW()
WHERE game_code = 'ddzz'
  AND description = '三人经典叫分斗地主，支持快速匹配、好友房与人机练习';
