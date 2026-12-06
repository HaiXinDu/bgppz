-- 系统管理员：账号状态与登录时间
ALTER TABLE app_user
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/BANNED';

ALTER TABLE app_user
    ADD COLUMN banned_reason VARCHAR(128) NULL;

ALTER TABLE app_user
    ADD COLUMN banned_at DATETIME NULL;

ALTER TABLE app_user
    ADD COLUMN last_login_at DATETIME NULL;

-- 原有管理员升级为超级管理员
UPDATE app_user SET role = 'SUPER_ADMIN' WHERE role = 'ADMIN';

CREATE INDEX idx_app_user_role ON app_user (role);
