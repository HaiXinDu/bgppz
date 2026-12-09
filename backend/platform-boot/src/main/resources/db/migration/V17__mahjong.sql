-- 第 4 阶段：欢乐麻将（经典推倒胡 108 张）
UPDATE game_catalog
SET enabled     = 1,
    coming_soon = 0,
    description = '四人经典推倒胡（108 张万条筒），支持快速匹配、好友房与人机补位',
    updated_at  = NOW()
WHERE game_code = 'mahjong';

CREATE TABLE IF NOT EXISTS mahjong_match
(
    id           BIGINT       NOT NULL,
    table_id     BIGINT       NOT NULL,
    room_code    VARCHAR(16)  NOT NULL,
    round_no     INT          NOT NULL,
    practice     TINYINT(1)   NOT NULL DEFAULT 0,
    base_score   INT          NOT NULL,
    dealer_seat  INT          NOT NULL,
    winner_seat  INT          NULL,
    loser_seat   INT          NULL,
    win_type     VARCHAR(24)  NOT NULL COMMENT 'ZIMO/DISCARD/DRAW',
    fan_summary  VARCHAR(128) NULL,
    multiplier   INT          NOT NULL DEFAULT 1,
    server_seed  CHAR(64)     NOT NULL,
    seed_commit  CHAR(64)     NOT NULL,
    players_json TEXT         NOT NULL,
    started_at   DATETIME     NOT NULL,
    ended_at     DATETIME     NOT NULL,
    PRIMARY KEY (id),
    KEY idx_mj_match_table (table_id, round_no),
    KEY idx_mj_match_ended (ended_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='麻将对局结算记录';

CREATE TABLE IF NOT EXISTS mahjong_player_record
(
    id          BIGINT       NOT NULL,
    match_id    BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL,
    room_code   VARCHAR(16)  NOT NULL,
    seat_no     INT          NOT NULL,
    practice    TINYINT(1)   NOT NULL DEFAULT 0,
    base_score  INT          NOT NULL,
    win_type    VARCHAR(24)  NOT NULL,
    fan_summary VARCHAR(128) NULL,
    won         TINYINT(1)   NOT NULL DEFAULT 0,
    delta       INT          NOT NULL DEFAULT 0,
    created_at  DATETIME     NOT NULL,
    PRIMARY KEY (id),
    KEY idx_mj_player_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='玩家麻将战绩';
