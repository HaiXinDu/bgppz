-- 斗地主 M0 基线表结构
-- 约定：主键统一雪花 ID，时间字段由应用写入，不使用数据库默认值；不使用外键，完整性由应用保证。
-- 注意：role 是 MySQL 8 保留字，手牌角色字段统一命名为 hand_role。

CREATE TABLE IF NOT EXISTS game_table
(
    id                 BIGINT      NOT NULL COMMENT '牌桌ID',
    room_code          VARCHAR(32) NOT NULL COMMENT '房间号',
    status             VARCHAR(24) NOT NULL COMMENT 'WAITING/PLAYING/CLOSED',
    seat_count         INT         NOT NULL DEFAULT 3,
    base_score         INT         NOT NULL DEFAULT 1 COMMENT '底分',
    round_no           INT         NOT NULL DEFAULT 0 COMMENT '已进行局数',
    server_seed        CHAR(64)    NOT NULL COMMENT 'hex(32字节)，仅服务端持有，结算后公布',
    server_seed_commit CHAR(64)    NOT NULL COMMENT 'SHA-256(serverSeed) 承诺值，开局即公开',
    created_at         DATETIME    NOT NULL,
    updated_at         DATETIME    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_room_code (room_code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='牌桌';

CREATE TABLE IF NOT EXISTS table_seat
(
    id         BIGINT   NOT NULL,
    table_id   BIGINT   NOT NULL,
    seat_no    INT      NOT NULL COMMENT '0/1/2',
    user_id    BIGINT   NULL,
    ready      TINYINT(1) NOT NULL DEFAULT 0,
    online     TINYINT(1) NOT NULL DEFAULT 0,
    robot      TINYINT(1) NOT NULL DEFAULT 0,
    score      INT      NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_table_seat (table_id, seat_no),
    KEY idx_seat_user (user_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='座位';

CREATE TABLE IF NOT EXISTS game_hand
(
    id            BIGINT      NOT NULL,
    table_id      BIGINT      NOT NULL,
    round_no      INT         NOT NULL,
    status        VARCHAR(24) NOT NULL COMMENT 'DEALING/BIDDING/PLAYING/SETTLE',
    landlord_seat INT         NULL,
    base_score    INT         NOT NULL,
    multiplier    INT         NOT NULL DEFAULT 1 COMMENT '炸弹与春天倍数',
    bottom_cards  VARCHAR(64) NULL COMMENT '底牌三张，逗号分隔',
    started_at    DATETIME    NOT NULL,
    ended_at      DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_table_round (table_id, round_no)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='一局牌';

CREATE TABLE IF NOT EXISTS game_session
(
    id                BIGINT      NOT NULL,
    hand_id           BIGINT      NOT NULL,
    seat_no           INT         NOT NULL,
    user_id           BIGINT      NOT NULL,
    deal_seed         CHAR(64)    NOT NULL COMMENT '本局实际使用的牌堆种子，结算后公布',
    deal_seed_commit  CHAR(64)    NOT NULL,
    deal_policy_id    BIGINT      NULL COMMENT '命中的发牌策略，NULL 表示纯随机',
    deal_swap_log     JSON        NULL COMMENT '置换明细，复盘与对外验证用',
    hand_features     JSON        NULL COMMENT '手牌特征向量',
    expected_winrate  DECIMAL(6, 5) NULL COMMENT '按特征查表得到的期望胜率',
    raw_score         INT         NULL COMMENT '真实产生分',
    final_score       INT         NULL COMMENT '对外分',
    is_synthetic      TINYINT(1)  NOT NULL DEFAULT 0,
    verify_status     VARCHAR(24) NOT NULL DEFAULT 'self_reported',
    started_at        DATETIME    NOT NULL,
    ended_at          DATETIME    NULL,
    PRIMARY KEY (id),
    KEY idx_session_hand (hand_id),
    KEY idx_session_user_time (user_id, started_at),
    KEY idx_session_policy (deal_policy_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='每位玩家每局的发牌与结算记录';

CREATE TABLE IF NOT EXISTS play_record
(
    id         BIGINT      NOT NULL,
    hand_id    BIGINT      NOT NULL,
    seq        INT         NOT NULL COMMENT '出牌序号，从 1 开始',
    seat_no    INT         NOT NULL,
    play_type  VARCHAR(24) NOT NULL COMMENT 'SINGLE/PAIR/.../BOMB/ROCKET/PASS',
    cards      VARCHAR(64) NOT NULL,
    is_pass    TINYINT(1)  NOT NULL DEFAULT 0,
    created_at DATETIME    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_hand_seq (hand_id, seq)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='出牌流水';

CREATE TABLE IF NOT EXISTS deal_policy
(
    id                 BIGINT       NOT NULL,
    name               VARCHAR(64)  NOT NULL,
    game_code          VARCHAR(32)  NOT NULL DEFAULT 'ddzz',
    target_type        VARCHAR(24)  NOT NULL COMMENT 'USER/USER_GROUP/NEWBIE',
    target_value       TEXT         NULL COMMENT '用户ID列表或规则表达式',
    objective          VARCHAR(32)  NOT NULL DEFAULT 'TARGET_WINRATE',
    target_winrate_min DECIMAL(6, 5) NOT NULL,
    target_winrate_max DECIMAL(6, 5) NOT NULL,
    trigger_condition  JSON         NULL COMMENT '如 {"totalGamesLt":5}',
    max_swaps          INT          NOT NULL DEFAULT 4,
    cooldown_window    INT          NOT NULL DEFAULT 20 COMMENT '冷却窗口局数',
    cooldown_max       INT          NOT NULL DEFAULT 1 COMMENT '窗口内最多命中次数',
    daily_quota        INT          NOT NULL DEFAULT 100,
    priority           INT          NOT NULL DEFAULT 100,
    start_at           DATETIME     NULL,
    end_at             DATETIME     NULL,
    status             VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ACTIVE/PAUSED/ARCHIVED',
    created_by         VARCHAR(64)  NOT NULL,
    approved_by        VARCHAR(64)  NULL,
    created_at         DATETIME     NOT NULL,
    updated_at         DATETIME     NOT NULL,
    PRIMARY KEY (id),
    KEY idx_policy_status (status),
    KEY idx_policy_game_target (game_code, target_type, priority)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='发牌干预策略';

CREATE TABLE IF NOT EXISTS control_audit
(
    id         BIGINT      NOT NULL,
    action     VARCHAR(32) NOT NULL COMMENT 'CREATE/UPDATE/PAUSE/HIT/ROLLBACK',
    policy_id  BIGINT      NULL,
    hand_id    BIGINT      NULL,
    user_id    BIGINT      NULL,
    actor      VARCHAR(64) NOT NULL,
    detail     JSON        NULL COMMENT '改动前后与依据',
    created_at DATETIME    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_audit_policy_time (policy_id, created_at),
    KEY idx_audit_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='干预审计，只追加';

CREATE TABLE IF NOT EXISTS winrate_table
(
    id           BIGINT       NOT NULL,
    version      VARCHAR(32)  NOT NULL COMMENT '标定版本，与策略解耦',
    hand_role    VARCHAR(16)  NOT NULL COMMENT 'LANDLORD/FARMER',
    bucket_key   VARCHAR(64)  NOT NULL COMMENT '特征分桶键',
    sample_count INT          NOT NULL,
    winrate      DECIMAL(6, 5) NOT NULL,
    created_at   DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_winrate_version_role_bucket (version, hand_role, bucket_key)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='手牌特征到期望胜率的标定表';
