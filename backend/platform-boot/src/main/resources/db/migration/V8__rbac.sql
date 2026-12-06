-- RBAC：角色、权限、角色权限、用户多角色
-- app_user.role 保留为主角色兼容字段，真实授权以 rbac_user_role 为准。

ALTER TABLE app_user
    MODIFY COLUMN role VARCHAR(32) NOT NULL DEFAULT 'PLAYER' COMMENT '主角色（兼容字段）';

CREATE TABLE IF NOT EXISTS rbac_role
(
    code        VARCHAR(32)  NOT NULL,
    name        VARCHAR(64)  NOT NULL,
    description VARCHAR(255) NULL,
    built_in    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '内置角色不可删除',
    admin_role  TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否可进入后台',
    created_at  DATETIME     NOT NULL,
    updated_at  DATETIME     NOT NULL,
    PRIMARY KEY (code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='RBAC 角色';

CREATE TABLE IF NOT EXISTS rbac_permission
(
    code           VARCHAR(64)  NOT NULL,
    name           VARCHAR(64)  NOT NULL,
    group_code     VARCHAR(32)  NOT NULL,
    sensitive_flag TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '仅 SUPER_ADMIN 可持有',
    description    VARCHAR(255) NULL,
    PRIMARY KEY (code),
    KEY idx_permission_group (group_code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='RBAC 权限';

CREATE TABLE IF NOT EXISTS rbac_role_permission
(
    role_code       VARCHAR(32) NOT NULL,
    permission_code VARCHAR(64) NOT NULL,
    PRIMARY KEY (role_code, permission_code),
    KEY idx_role_permission_permission (permission_code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='角色权限';

CREATE TABLE IF NOT EXISTS rbac_user_role
(
    user_id    BIGINT      NOT NULL,
    role_code  VARCHAR(32) NOT NULL,
    created_at DATETIME    NOT NULL,
    PRIMARY KEY (user_id, role_code),
    KEY idx_user_role_role (role_code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='用户角色';

INSERT INTO rbac_role (code, name, description, built_in, admin_role, created_at, updated_at)
VALUES ('SUPER_ADMIN', '超级管理员', '拥有全部权限，包括敏感操作', 1, 1, NOW(), NOW()),
       ('ADMIN', '运营主管', '管理策略、对局数据和告警', 1, 1, NOW(), NOW()),
       ('OPERATOR', '运营', '配置发牌策略与查看数据', 1, 1, NOW(), NOW()),
       ('AUDITOR', '审计', '只读查看策略、对局与审计流水', 1, 1, NOW(), NOW()),
       ('SUPPORT', '客服', '处理用户账号与在线牌桌', 1, 1, NOW(), NOW()),
       ('PLAYER', '玩家', '无后台权限', 1, 0, NOW(), NOW());

INSERT INTO rbac_permission (code, name, group_code, sensitive_flag, description)
VALUES ('policy:read', '查看策略', 'policy', 0, '查看发牌策略与命中预览'),
       ('policy:write', '编辑策略', 'policy', 0, '创建、修改、启停发牌策略'),
       ('hand:read', '查看对局', 'hand', 0, '查看对局列表与趋势'),
       ('hand:replay', '对局复盘', 'hand', 0, '按种子和流水复盘对局'),
       ('alert:read', '查看告警', 'alert', 0, '查看手牌分布告警'),
       ('alert:run', '触发监控', 'alert', 0, '手动运行分布监控'),
       ('audit:read', '审计流水', 'audit', 0, '查看后台操作审计'),
       ('stats:read', '概览统计', 'stats', 0, '查看后台概览指标'),
       ('user:read', '查看用户', 'user', 0, '查看用户列表与详情'),
       ('user:write', '用户状态与积分', 'user', 0, '封禁/解封用户、修改积分'),
       ('user:reset', '重置用户密码', 'user', 0, '向用户发送密码重置邮件'),
       ('user:role', '分配用户角色', 'user', 1, '修改用户的 RBAC 角色'),
       ('table:read', '查看牌桌', 'table', 0, '查看在线牌桌'),
       ('table:dissolve', '解散牌桌', 'table', 0, '强制解散在线牌桌'),
       ('system:info', '系统状态', 'system', 0, '查看运行时与资源状态'),
       ('system:config', '干预总开关', 'system', 1, '开启或关闭发牌干预'),
       ('role:manage', '角色权限管理', 'rbac', 1, '管理角色与权限矩阵');

INSERT INTO rbac_role_permission (role_code, permission_code)
SELECT 'SUPER_ADMIN', code FROM rbac_permission;

INSERT INTO rbac_role_permission (role_code, permission_code)
VALUES ('ADMIN', 'policy:read'), ('ADMIN', 'policy:write'),
       ('ADMIN', 'hand:read'), ('ADMIN', 'hand:replay'),
       ('ADMIN', 'alert:read'), ('ADMIN', 'alert:run'),
       ('ADMIN', 'audit:read'), ('ADMIN', 'stats:read'),
       ('ADMIN', 'table:read'), ('ADMIN', 'system:info'),
       ('OPERATOR', 'policy:read'), ('OPERATOR', 'policy:write'),
       ('OPERATOR', 'hand:read'), ('OPERATOR', 'hand:replay'),
       ('OPERATOR', 'alert:read'), ('OPERATOR', 'stats:read'),
       ('AUDITOR', 'policy:read'), ('AUDITOR', 'hand:read'),
       ('AUDITOR', 'hand:replay'), ('AUDITOR', 'alert:read'),
       ('AUDITOR', 'audit:read'), ('AUDITOR', 'stats:read'),
       ('SUPPORT', 'user:read'), ('SUPPORT', 'user:write'),
       ('SUPPORT', 'user:reset'), ('SUPPORT', 'table:read'),
       ('SUPPORT', 'table:dissolve');

-- 旧角色迁移为用户角色
INSERT IGNORE INTO rbac_user_role (user_id, role_code, created_at)
SELECT id,
       CASE
           WHEN role IN ('SUPER_ADMIN', 'ADMIN', 'OPERATOR', 'AUDITOR', 'SUPPORT', 'PLAYER') THEN role
           ELSE 'PLAYER'
           END,
       NOW()
FROM app_user;

UPDATE app_user
SET role = 'PLAYER'
WHERE role NOT IN ('SUPER_ADMIN', 'ADMIN', 'OPERATOR', 'AUDITOR', 'SUPPORT', 'PLAYER');
