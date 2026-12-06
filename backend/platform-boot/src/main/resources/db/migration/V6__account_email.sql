-- 账号体系：邮箱登录与找回密码
ALTER TABLE app_user
    ADD COLUMN email VARCHAR(128) NULL COMMENT '邮箱，可用于登录与找回密码';

CREATE UNIQUE INDEX uk_app_user_email ON app_user (email);

ALTER TABLE app_user
    ADD COLUMN password_updated_at DATETIME NULL COMMENT '最近一次改密时间';
