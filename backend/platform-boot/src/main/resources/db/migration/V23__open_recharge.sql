-- 开放充值：第三方平台绑定站内账号，并在其平台支付成功后调用本站发货加蛙币
CREATE TABLE IF NOT EXISTS open_user_binding
(
    id               BIGINT       NOT NULL,
    app_id           VARCHAR(64)  NOT NULL COMMENT '合作方 appId',
    external_user_id VARCHAR(128) NOT NULL COMMENT '合作方平台用户 ID',
    user_id          BIGINT       NOT NULL COMMENT '站内用户 ID',
    created_at       DATETIME     NOT NULL,
    updated_at       DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_open_binding_external (app_id, external_user_id),
    KEY idx_open_binding_user (user_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='开放平台用户绑定';

CREATE TABLE IF NOT EXISTS open_recharge_order
(
    id                BIGINT       NOT NULL,
    order_no          VARCHAR(40)  NOT NULL COMMENT '站内开放订单号',
    app_id            VARCHAR(64)  NOT NULL,
    partner_order_no  VARCHAR(64)  NOT NULL COMMENT '合作方订单号',
    external_user_id  VARCHAR(128) NOT NULL,
    user_id           BIGINT       NOT NULL,
    package_code      VARCHAR(32)  NOT NULL,
    package_name      VARCHAR(64)  NOT NULL,
    amount_fen        INT          NOT NULL COMMENT '档位售价，单位分',
    paid_amount_fen   INT          NULL COMMENT '合作方实际收款，单位分',
    coin              INT          NOT NULL COMMENT '到账蛙币，含赠送',
    status            VARCHAR(16)  NOT NULL COMMENT 'PAID',
    partner_paid_at   DATETIME     NULL COMMENT '合作方支付时间',
    paid_at           DATETIME     NOT NULL COMMENT '本站发货时间',
    created_at        DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_open_order_no (order_no),
    UNIQUE KEY uk_open_partner_order (app_id, partner_order_no),
    KEY idx_open_order_user (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='开放平台充值订单';
