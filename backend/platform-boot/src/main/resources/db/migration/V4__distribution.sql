-- 分布监控：记录每局期望胜率与胜负，并保存异常告警
ALTER TABLE game_session
    ADD COLUMN won TINYINT(1) NULL COMMENT '是否获胜，结算后回填';

CREATE TABLE IF NOT EXISTS distribution_alert
(
    id           BIGINT      NOT NULL,
    user_id      BIGINT      NOT NULL,
    sample_count INT         NOT NULL,
    ks_statistic DOUBLE      NOT NULL,
    p_value      DOUBLE      NOT NULL,
    window_start DATETIME    NOT NULL,
    window_end   DATETIME    NOT NULL,
    created_at   DATETIME    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_alert_user (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='手牌分布异常告警';
