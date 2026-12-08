-- 合作方充值：档位配置与充值订单
CREATE TABLE IF NOT EXISTS recharge_package
(
    id         BIGINT      NOT NULL,
    code       VARCHAR(32) NOT NULL COMMENT '合作方档位编码，下单时传给充值平台',
    name       VARCHAR(64) NOT NULL,
    price_fen  INT         NOT NULL COMMENT '售价，单位分',
    coin       INT         NOT NULL COMMENT '基础金币',
    bonus_coin INT         NOT NULL DEFAULT 0 COMMENT '赠送金币',
    enabled    TINYINT(1)  NOT NULL DEFAULT 1,
    sort_no    INT         NOT NULL DEFAULT 0,
    created_at DATETIME    NOT NULL,
    updated_at DATETIME    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_recharge_package_code (code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='充值档位';

CREATE TABLE IF NOT EXISTS recharge_order
(
    id                 BIGINT      NOT NULL,
    order_no           VARCHAR(40) NOT NULL COMMENT '站内订单号',
    user_id            BIGINT      NOT NULL,
    package_code       VARCHAR(32) NOT NULL,
    amount_fen         INT         NOT NULL,
    coin               INT         NOT NULL COMMENT '本单到账金币，含赠送',
    status             VARCHAR(16) NOT NULL COMMENT 'CREATED/PAID/FAILED/CLOSED',
    ticket             VARCHAR(256) NULL COMMENT '平台免登录票据',
    pay_url            VARCHAR(512) NULL,
    partner_order_no   VARCHAR(64) NULL COMMENT '平台订单号',
    partner_event_id   VARCHAR(64) NULL COMMENT '平台回调事件ID，用于幂等',
    raw_callback       TEXT        NULL,
    created_at         DATETIME    NOT NULL,
    paid_at            DATETIME    NULL,
    updated_at         DATETIME    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_recharge_order_no (order_no),
    UNIQUE KEY uk_recharge_partner_order (partner_order_no),
    UNIQUE KEY uk_recharge_partner_event (partner_event_id),
    KEY idx_recharge_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='充值订单';

INSERT INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, enabled, sort_no, created_at, updated_at)
SELECT 1301, 'wz_6', '6 元档', 600, 600, 0, 1, 10, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM recharge_package WHERE code = 'wz_6');

INSERT INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, enabled, sort_no, created_at, updated_at)
SELECT 1302, 'wz_30', '30 元档', 3000, 3000, 0, 1, 20, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM recharge_package WHERE code = 'wz_30');

INSERT INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, enabled, sort_no, created_at, updated_at)
SELECT 1303, 'wz_68', '68 元档', 6800, 6800, 0, 1, 30, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM recharge_package WHERE code = 'wz_68');

INSERT INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, enabled, sort_no, created_at, updated_at)
SELECT 1304, 'wz_98', '98 元档', 9800, 9800, 0, 1, 40, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM recharge_package WHERE code = 'wz_98');
