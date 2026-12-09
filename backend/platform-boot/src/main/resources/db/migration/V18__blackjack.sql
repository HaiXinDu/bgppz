-- 第 5 阶段：经典 21 点（Blackjack）及第 6/7 阶段目录预留
INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'blackjack', '经典 21 点', 'BLACKJACK', '/games/blackjack', '单副 52 张标准 21 点，支持要牌/停牌/双倍，BlackJack 3:2 赔付，种子可验证', 1, 0, 10, 500, 100000, 60, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'blackjack');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'baccarat', '经典百家乐', 'BACCARAT', '/games/baccarat', '八副牌标准百家乐，支持庄/闲/和与对子投注及大路走势（第 6 阶段上线）', 0, 1, 10, 1000, 100000, 70, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'baccarat');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'holdem', '德州扑克', 'HOLDEM', '/games/holdem', '无限注德州扑克牌桌，支持盲注/加注/全下与七选五比牌（第 7 阶段上线）', 0, 1, 10, 500, 100000, 80, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'holdem');

CREATE TABLE IF NOT EXISTS blackjack_hand
(
    id                BIGINT      NOT NULL,
    user_id           BIGINT      NOT NULL,
    client_req_id     VARCHAR(64) NULL COMMENT '客户端幂等请求号',
    bet_amount        INT         NOT NULL COMMENT '当前总下注（双倍后翻倍）',
    doubled           TINYINT(1)  NOT NULL DEFAULT 0,
    deck_json         TEXT        NOT NULL COMMENT '52 张完整牌靴（含已发牌，按发牌游标使用）',
    player_cards_json TEXT        NOT NULL,
    dealer_cards_json TEXT        NOT NULL,
    status            VARCHAR(16) NOT NULL COMMENT 'PLAYING / SETTLED',
    outcome           VARCHAR(24) NULL COMMENT 'BLACKJACK / WIN / PUSH / LOSE / BUST',
    payout_amount     INT         NOT NULL DEFAULT 0,
    net_amount        INT         NOT NULL DEFAULT 0,
    balance_after     INT         NOT NULL DEFAULT 0,
    server_seed       CHAR(64)    NOT NULL,
    seed_commit       CHAR(64)    NOT NULL,
    created_at        DATETIME    NOT NULL,
    settled_at        DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bj_user_req (user_id, client_req_id),
    KEY idx_bj_user_status (user_id, status),
    KEY idx_bj_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='经典21点牌局记录';
