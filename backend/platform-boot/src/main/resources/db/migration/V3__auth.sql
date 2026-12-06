-- 账号体系：用户名与密码哈希
ALTER TABLE app_user
    ADD COLUMN username VARCHAR(64) NULL COMMENT '登录名';

ALTER TABLE app_user
    ADD COLUMN password_hash VARCHAR(160) NULL COMMENT 'PBKDF2 哈希';

CREATE UNIQUE INDEX uk_app_user_username ON app_user (username);
