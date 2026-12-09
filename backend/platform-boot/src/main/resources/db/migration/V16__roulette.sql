-- 第 3 阶段：幸运轮盘（百人同屏定时场）
UPDATE game_catalog
SET enabled     = 1,
    coming_soon = 0,
    description = '欧式单零 37 格百人同屏定时场，红黑大小单号实时押注与路单走势',
    updated_at  = NOW()
WHERE game_code = 'roulette';

CREATE TABLE IF NOT EXISTS roulette_round
(
    id             BIGINT      NOT NULL,
    round_no       VARCHAR(24) NOT NULL COMMENT '轮次号，如 20261208-0001',
    status         VARCHAR(16) NOT NULL COMMENT 'BETTING/SPINNING/SETTLED',
    bet_open_at    DATETIME    NOT NULL,
    bet_close_at   DATETIME    NOT NULL,
    settle_at      DATETIME    NOT NULL,
    next_round_at  DATETIME    NOT NULL,
    settled_at     DATETIME    NULL,
    server_seed    CHAR(64)    NOT NULL,
    seed_commit    CHAR(64)    NOT NULL,
    winning_number INT         NULL,
    winning_color  VARCHAR(12) NULL COMMENT 'GREEN/RED/BLACK',
    bet_count      INT         NOT NULL DEFAULT 0,
    total_bet      INT         NOT NULL DEFAULT 0,
    total_payout   INT         NOT NULL DEFAULT 0,
    winner_count   INT         NOT NULL DEFAULT 0,
    created_at     DATETIME    NOT NULL,
    updated_at     DATETIME    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_roulette_round_no (round_no),
    KEY idx_roulette_round_status_time (status, bet_close_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='轮盘局次';

CREATE TABLE IF NOT EXISTS roulette_bet
(
    id            BIGINT      NOT NULL,
    round_id      BIGINT      NOT NULL,
    round_no      VARCHAR(24) NOT NULL,
    user_id       BIGINT      NOT NULL,
    client_req_id VARCHAR(64) NULL COMMENT '客户端幂等请求号',
    bet_type      VARCHAR(16) NOT NULL COMMENT 'RED/BLACK/ODD/EVEN/LOW/HIGH/DOZEN_1/DOZEN_2/DOZEN_3/STRAIGHT',
    bet_number    INT         NULL COMMENT '单号押注数字 0-36',
    bet_key       VARCHAR(24) NOT NULL COMMENT '聚合区域键，如 RED 或 STRAIGHT:17',
    bet_amount    INT         NOT NULL,
    multiplier    INT         NOT NULL,
    status        VARCHAR(16) NOT NULL COMMENT 'PENDING/WON/LOST',
    payout_amount INT         NOT NULL DEFAULT 0,
    created_at    DATETIME    NOT NULL,
    settled_at    DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_roulette_user_req (user_id, client_req_id),
    KEY idx_roulette_bet_round_status (round_id, status),
    KEY idx_roulette_bet_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='轮盘押注记录';
