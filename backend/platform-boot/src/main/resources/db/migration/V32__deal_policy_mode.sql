ALTER TABLE deal_policy
    ADD COLUMN game_mode VARCHAR(24) NOT NULL DEFAULT 'ALL' COMMENT '生效模式: ALL/CLASSIC/NO_SHUFFLE' AFTER game_code;

ALTER TABLE game_hand
    ADD COLUMN policy_id BIGINT NULL COMMENT '本局命中的发牌策略ID' AFTER game_mode,
    ADD COLUMN policy_target_seat INT NULL COMMENT '本局策略生效目标座位 0/1/2' AFTER policy_id;

CREATE INDEX idx_game_hand_policy_started ON game_hand (policy_id, started_at);

UPDATE game_hand h
    JOIN (SELECT hand_id, MAX(deal_policy_id) AS pid
          FROM game_session
          WHERE deal_policy_id IS NOT NULL
          GROUP BY hand_id) s ON s.hand_id = h.id
SET h.policy_id = s.pid
WHERE h.policy_id IS NULL;
