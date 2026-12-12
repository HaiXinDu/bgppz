-- 统一游戏规则草稿、不可变版本与当前生效指针
CREATE TABLE IF NOT EXISTS game_rule_draft
(
    game_code     VARCHAR(32)  NOT NULL,
    schema_version INT         NOT NULL DEFAULT 1,
    rules_json    JSON         NOT NULL,
    revision      BIGINT       NOT NULL DEFAULT 0,
    updated_by    VARCHAR(64)  NOT NULL,
    updated_at    DATETIME     NOT NULL,
    PRIMARY KEY (game_code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='游戏规则草稿';

CREATE TABLE IF NOT EXISTS game_rule_version
(
    id               BIGINT       NOT NULL,
    game_code        VARCHAR(32)   NOT NULL,
    version_no       INT          NOT NULL,
    schema_version   INT          NOT NULL,
    algorithm_version VARCHAR(64)  NOT NULL,
    rules_json       JSON         NOT NULL,
    rules_hash       CHAR(64)      NOT NULL,
    created_by       VARCHAR(64)   NOT NULL,
    created_at       DATETIME     NOT NULL,
    reason           VARCHAR(255)  NOT NULL DEFAULT '',
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_rule_version (game_code, version_no),
    KEY idx_game_rule_version_time (game_code, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='不可变游戏规则版本';

CREATE TABLE IF NOT EXISTS game_rule_active
(
    game_code         VARCHAR(32) NOT NULL,
    active_version_id BIGINT      NOT NULL,
    revision          BIGINT      NOT NULL DEFAULT 0,
    updated_at        DATETIME    NOT NULL,
    PRIMARY KEY (game_code),
    KEY idx_rule_active_version (active_version_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='游戏当前生效规则指针';
