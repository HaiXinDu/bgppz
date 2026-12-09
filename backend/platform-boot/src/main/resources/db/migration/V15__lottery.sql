-- 第 2 阶段：幸运双色球（期号制、定时开奖与批量幂等兑奖）
UPDATE game_catalog
SET enabled     = 1,
    coming_soon = 0,
    description = '每 5 分钟一期，6 红 1 蓝选号冲击奖池，开售前公示公平种子哈希',
    updated_at  = NOW()
WHERE game_code = 'lottery';

CREATE TABLE IF NOT EXISTS lottery_issue
(
    id           BIGINT      NOT NULL,
    issue_no     VARCHAR(24) NOT NULL COMMENT '期号，如 20261208-001',
    status       VARCHAR(16) NOT NULL COMMENT 'OPEN/DRAWING/SETTLED',
    open_at      DATETIME    NOT NULL,
    close_at     DATETIME    NOT NULL,
    draw_at      DATETIME    NOT NULL,
    settled_at   DATETIME    NULL,
    server_seed  CHAR(64)    NOT NULL,
    seed_commit  CHAR(64)    NOT NULL,
    red_balls    VARCHAR(32) NULL COMMENT '6个排序红球，逗号分隔',
    blue_ball    INT         NULL,
    ticket_count INT         NOT NULL DEFAULT 0,
    total_bet    INT         NOT NULL DEFAULT 0,
    total_payout INT         NOT NULL DEFAULT 0,
    winner_count INT         NOT NULL DEFAULT 0,
    created_at   DATETIME    NOT NULL,
    updated_at   DATETIME    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_lottery_issue_no (issue_no),
    KEY idx_lottery_issue_status_draw (status, draw_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='双色球期号';

CREATE TABLE IF NOT EXISTS lottery_ticket
(
    id            BIGINT      NOT NULL,
    issue_id      BIGINT      NOT NULL,
    issue_no      VARCHAR(24) NOT NULL,
    user_id       BIGINT      NOT NULL,
    client_req_id VARCHAR(64) NULL COMMENT '客户端幂等请求号',
    red_balls     VARCHAR(32) NOT NULL COMMENT '6个排序红球，逗号分隔',
    blue_ball     INT         NOT NULL,
    multiple      INT         NOT NULL DEFAULT 1,
    bet_amount    INT         NOT NULL,
    status        VARCHAR(16) NOT NULL COMMENT 'PENDING/WON/LOST',
    prize_level   INT         NOT NULL DEFAULT 0 COMMENT '0未中奖，1~6对应一至六等奖',
    red_hits      INT         NOT NULL DEFAULT 0,
    blue_hit      TINYINT(1)  NOT NULL DEFAULT 0,
    payout_amount INT         NOT NULL DEFAULT 0,
    created_at    DATETIME    NOT NULL,
    settled_at    DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_lottery_user_req (user_id, client_req_id),
    KEY idx_lottery_ticket_issue_status (issue_id, status),
    KEY idx_lottery_ticket_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='双色球投注订单';
