-- 玩家积分与基础信息
CREATE TABLE IF NOT EXISTS app_user
(
    id         BIGINT      NOT NULL,
    nickname   VARCHAR(64) NULL,
    score      INT         NOT NULL DEFAULT 0,
    created_at DATETIME    NOT NULL,
    updated_at DATETIME    NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='玩家积分';

-- 默认一条演示用策略：新手前 5 局给到 52%~60% 期望胜率
INSERT INTO deal_policy (id, name, game_code, target_type, target_value, objective,
                         target_winrate_min, target_winrate_max, trigger_condition,
                         max_swaps, cooldown_window, cooldown_max, daily_quota, priority,
                         status, created_by, created_at, updated_at)
SELECT 1001, '新手保护', 'ddzz', 'NEWBIE', '5', 'TARGET_WINRATE',
       0.52000, 0.60000, '{"totalGamesLt":5}',
       4, 20, 1, 500, 10, 'ACTIVE', 'system', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM deal_policy WHERE id = 1001);
