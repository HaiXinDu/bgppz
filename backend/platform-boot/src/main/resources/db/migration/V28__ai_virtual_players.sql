-- AI 模拟玩家系统：账号标记、人格档案与运行时配置

ALTER TABLE app_user
    ADD COLUMN is_bot TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否AI模拟玩家';

CREATE INDEX idx_app_user_is_bot ON app_user (is_bot);

CREATE TABLE IF NOT EXISTS ai_bot_config
(
    id              INT          NOT NULL PRIMARY KEY,
    enabled         TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否开启AI模拟玩家总开关',
    disguise_tables TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '匹配牌桌机器人是否伪装为真人',
    target_online   INT          NOT NULL DEFAULT 12 COMMENT '目标同时在线AI人数',
    activity_level  VARCHAR(16)  NOT NULL DEFAULT 'NORMAL' COMMENT '活跃度: LOW/NORMAL/HIGH',
    enabled_games   VARCHAR(255) NOT NULL DEFAULT 'ddzz,mahjong,slot,roulette,lottery,blackjack,baccarat,holdem' COMMENT '启用模拟的游戏编码(逗号分隔)',
    updated_by      VARCHAR(64)  NULL,
    updated_at      DATETIME     NOT NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='AI模拟玩家运行时配置';

INSERT IGNORE INTO ai_bot_config (id, enabled, disguise_tables, target_online, activity_level, enabled_games, updated_by, updated_at)
VALUES (1, 1, 1, 12, 'NORMAL', 'ddzz,mahjong,slot,roulette,lottery,blackjack,baccarat,holdem', 'system', NOW());

CREATE TABLE IF NOT EXISTS ai_bot_profile
(
    user_id         BIGINT       NOT NULL PRIMARY KEY COMMENT '关联 app_user.id',
    style           VARCHAR(16)  NOT NULL DEFAULT 'NORMAL' COMMENT '风格: CONSERVATIVE/NORMAL/BOLD',
    preferred_games VARCHAR(255) NOT NULL COMMENT '偏好游戏(逗号分隔)',
    active          TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否参与调度',
    created_at      DATETIME     NOT NULL,
    updated_at      DATETIME     NOT NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='AI模拟玩家人格档案';
