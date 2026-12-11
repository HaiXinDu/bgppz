-- 站内手工充值：玩家提交申请，后台人工审核通过后发放蛙币
CREATE TABLE IF NOT EXISTS recharge_application
(
    id                BIGINT       NOT NULL,
    apply_no          VARCHAR(40)  NOT NULL COMMENT '申请单号',
    user_id           BIGINT       NOT NULL,
    package_code      VARCHAR(32)  NOT NULL,
    package_name      VARCHAR(64)  NOT NULL,
    amount_fen        INT          NOT NULL COMMENT '申请金额，单位分',
    coin              INT          NOT NULL COMMENT '审核通过后到账蛙币，含赠送',
    status            VARCHAR(16)  NOT NULL COMMENT 'PENDING/APPROVED/REJECTED/CANCELLED',
    agreement_version VARCHAR(16)  NOT NULL COMMENT '同意的协议版本',
    agreed_at         DATETIME     NOT NULL COMMENT '同意协议时间',
    remark            VARCHAR(255) NULL COMMENT '玩家备注',
    review_remark     VARCHAR(255) NULL COMMENT '审核备注或拒绝原因',
    reviewer          VARCHAR(64)  NULL COMMENT '审核人',
    reviewed_at       DATETIME     NULL,
    created_at        DATETIME     NOT NULL,
    updated_at        DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_recharge_apply_no (apply_no),
    KEY idx_recharge_apply_status_time (status, created_at),
    KEY idx_recharge_apply_user_time (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='手工充值申请';

INSERT IGNORE INTO rbac_permission (code, name, group_code, sensitive_flag, description)
VALUES ('recharge:read', '查看充值申请', 'recharge', 0, '查看充值申请与审核记录'),
       ('recharge:manage', '审核充值申请', 'recharge', 1, '通过或拒绝充值申请并发放蛙币');

INSERT IGNORE INTO rbac_role_permission (role_code, permission_code)
VALUES ('ADMIN', 'recharge:read'),
       ('ADMIN', 'recharge:manage'),
       ('OPERATOR', 'recharge:read'),
       ('SUPPORT', 'recharge:read'),
       ('AUDITOR', 'recharge:read');
