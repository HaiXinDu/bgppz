-- 第 7 阶段：德州扑克（Hold'em）
UPDATE game_catalog
SET enabled     = 1,
    coming_soon = 0,
    description = '经典单挑德州扑克（翻牌/转牌/河牌四街下注），支持过牌、加注、重注与弃牌，七选五精准比牌与种子可验证',
    updated_at  = NOW()
WHERE game_code = 'holdem';

CREATE TABLE IF NOT EXISTS holdem_hand
(
    id                   BIGINT       NOT NULL,
    user_id              BIGINT       NOT NULL,
    client_req_id        VARCHAR(64)  NULL COMMENT '客户端幂等请求号',
    ante_amount          INT          NOT NULL,
    player_invested      INT          NOT NULL,
    pot_amount           INT          NOT NULL,
    street               VARCHAR(16)  NOT NULL COMMENT 'PREFLOP/FLOP/TURN/RIVER/SHOWDOWN',
    status               VARCHAR(16)  NOT NULL COMMENT 'PLAYING/SETTLED',
    outcome              VARCHAR(24)  NULL COMMENT 'WIN/LOSE/SPLIT/FOLD/DEALER_FOLD',
    deck_json            TEXT         NOT NULL,
    player_cards_json    VARCHAR(64)  NOT NULL,
    dealer_cards_json    VARCHAR(64)  NOT NULL,
    community_cards_json VARCHAR(128) NOT NULL,
    player_hand_rank     VARCHAR(32)  NULL,
    dealer_hand_rank     VARCHAR(32)  NULL,
    last_action_note     VARCHAR(128) NULL,
    payout_amount        INT          NOT NULL DEFAULT 0,
    net_amount           INT          NOT NULL DEFAULT 0,
    balance_after        INT          NOT NULL DEFAULT 0,
    server_seed          CHAR(64)     NOT NULL,
    seed_commit          CHAR(64)     NOT NULL,
    created_at           DATETIME     NOT NULL,
    settled_at           DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_holdem_user_req (user_id, client_req_id),
    KEY idx_holdem_user_status (user_id, status),
    KEY idx_holdem_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='德州扑克牌局记录';
