-- 金币系统：现有积分字段改造为金币余额，并新增收支流水
ALTER TABLE app_user
    CHANGE COLUMN score coin_balance INT NOT NULL DEFAULT 0 COMMENT '金币余额';

CREATE TABLE IF NOT EXISTS coin_ledger
(
    id            BIGINT       NOT NULL,
    user_id       BIGINT       NOT NULL,
    delta         INT          NOT NULL COMMENT '本次增减，正为获得，负为消耗',
    balance_after INT          NOT NULL COMMENT '本次变动后的金币余额',
    source        VARCHAR(24)  NOT NULL COMMENT 'REGISTER_BONUS/ENTRY/SETTLE/REFUND/ADMIN_ADJUST',
    table_id      BIGINT       NULL COMMENT '关联牌桌',
    hand_id       BIGINT       NULL COMMENT '关联对局',
    round_no      INT          NULL COMMENT '关联局数',
    operator      VARCHAR(64)  NULL COMMENT '后台操作人',
    remark        VARCHAR(255) NULL,
    created_at    DATETIME     NOT NULL,
    PRIMARY KEY (id),
    KEY idx_coin_user_time (user_id, created_at),
    KEY idx_coin_hand (hand_id),
    KEY idx_coin_table_round (table_id, round_no)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='金币收支流水';
