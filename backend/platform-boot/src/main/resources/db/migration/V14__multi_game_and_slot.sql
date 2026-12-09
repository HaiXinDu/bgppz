-- 多游戏平台底座与幸运老虎机（第 1 阶段）
-- 1. 扩展蛙币收支流水：增加游戏编码与业务幂等键
ALTER TABLE coin_ledger
    ADD COLUMN game_code VARCHAR(32) NULL COMMENT '所属游戏编码（ddzz/slot/lottery/roulette/mahjong/platform）' AFTER source,
    ADD COLUMN biz_id    VARCHAR(64) NULL COMMENT '业务幂等键，防止重复扣款或重复派奖' AFTER game_code,
    ADD UNIQUE KEY uk_coin_biz_id (biz_id),
    ADD KEY idx_coin_game_time (game_code, created_at);

UPDATE coin_ledger
SET game_code = 'ddzz'
WHERE game_code IS NULL
  AND source IN ('ENTRY', 'SETTLE', 'REFUND');

-- 2. 平台统一游戏目录与限额配置
CREATE TABLE IF NOT EXISTS game_catalog
(
    game_code   VARCHAR(32)  NOT NULL COMMENT '游戏唯一编码',
    name        VARCHAR(64)  NOT NULL COMMENT '展示名称',
    category    VARCHAR(24)  NOT NULL COMMENT 'CARD/SLOT/LOTTERY/ROULETTE/MAHJONG',
    route_path  VARCHAR(128) NOT NULL COMMENT '门户路由路径',
    description VARCHAR(255) NOT NULL DEFAULT '',
    enabled     TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否开放游玩',
    coming_soon TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否敬请期待',
    min_bet     INT          NOT NULL DEFAULT 1 COMMENT '最小下注额度',
    max_bet     INT          NOT NULL DEFAULT 1000 COMMENT '最大下注额度',
    max_payout  INT          NOT NULL DEFAULT 100000 COMMENT '单局最高赔付封顶',
    sort_no     INT          NOT NULL DEFAULT 0,
    updated_at  DATETIME     NOT NULL,
    PRIMARY KEY (game_code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='统一游戏目录与限额配置';

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'ddzz', '经典斗地主', 'CARD', '/', '三人经典叫分斗地主，支持快速匹配、好友房与人机练习', 1, 0, 1, 100, 100000, 10, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'ddzz');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'slot', '幸运老虎机', 'SLOT', '/games/slot', '3×3 五线经典老虎机，百搭王冠连线即奖，公平种子可验证', 1, 0, 10, 500, 100000, 20, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'slot');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'lottery', '幸运双色球', 'LOTTERY', '/games/lottery', '期号制定时开奖，红蓝选号冲击奖池（第 2 阶段上线）', 0, 1, 10, 500, 500000, 30, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'lottery');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'roulette', '幸运轮盘', 'ROULETTE', '/games/roulette', '百人同屏定时开奖，实时下注与路单走势（第 3 阶段上线）', 0, 1, 10, 1000, 100000, 40, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'roulette');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'mahjong', '欢乐麻将', 'MAHJONG', '/games/mahjong', '四人经典国粹牌桌，实时对战与人机补位（第 4 阶段上线）', 0, 1, 1, 100, 100000, 50, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'mahjong');

-- 3. 幸运老虎机对局记录
CREATE TABLE IF NOT EXISTS slot_spin
(
    id             BIGINT       NOT NULL,
    user_id        BIGINT       NOT NULL,
    client_req_id  VARCHAR(64)  NULL COMMENT '客户端幂等请求号',
    bet_amount     INT          NOT NULL,
    payout_amount  INT          NOT NULL,
    net_amount     INT          NOT NULL,
    multiplier     INT          NOT NULL DEFAULT 0,
    grid_json      VARCHAR(255) NOT NULL COMMENT '3x3 符号矩阵',
    win_lines_json TEXT         NULL COMMENT '中奖线明细',
    server_seed    CHAR(64)     NOT NULL,
    seed_commit    CHAR(64)     NOT NULL,
    balance_after  INT          NOT NULL,
    created_at     DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_slot_user_req (user_id, client_req_id),
    KEY idx_slot_user_time (user_id, created_at),
    KEY idx_slot_created (created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='幸运老虎机旋转记录';
