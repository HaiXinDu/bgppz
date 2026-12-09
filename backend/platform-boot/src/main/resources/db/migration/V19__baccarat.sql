-- 第 6 阶段：经典百家乐（Baccarat）
UPDATE game_catalog
SET enabled     = 1,
    coming_soon = 0,
    description = '八副牌免佣经典百家乐，支持庄/闲/和与对子多区投注、珠盘路与大路走势，公平种子可验证',
    updated_at  = NOW()
WHERE game_code = 'baccarat';

CREATE TABLE IF NOT EXISTS baccarat_round
(
    id                BIGINT       NOT NULL,
    user_id           BIGINT       NOT NULL,
    client_req_id     VARCHAR(64)  NULL COMMENT '客户端幂等请求号',
    bets_json         TEXT         NOT NULL COMMENT '多区下注与结算明细',
    total_bet         INT          NOT NULL,
    total_payout      INT          NOT NULL,
    net_amount        INT          NOT NULL,
    player_cards_json VARCHAR(128) NOT NULL,
    banker_cards_json VARCHAR(128) NOT NULL,
    player_points     INT          NOT NULL,
    banker_points     INT          NOT NULL,
    winner            VARCHAR(16)  NOT NULL COMMENT 'PLAYER / BANKER / TIE',
    player_pair       TINYINT(1)   NOT NULL DEFAULT 0,
    banker_pair       TINYINT(1)   NOT NULL DEFAULT 0,
    banker_six        TINYINT(1)   NOT NULL DEFAULT 0,
    balance_after     INT          NOT NULL,
    server_seed       CHAR(64)     NOT NULL,
    seed_commit       CHAR(64)     NOT NULL,
    created_at        DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bacc_user_req (user_id, client_req_id),
    KEY idx_bacc_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='经典百家乐对局记录';
