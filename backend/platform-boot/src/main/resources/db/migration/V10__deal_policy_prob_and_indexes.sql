-- 策略触发概率与高频后台查询索引
ALTER TABLE deal_policy
    ADD COLUMN hit_rate DECIMAL(5, 4) NOT NULL DEFAULT 1.0000 COMMENT '触发概率 0~1' AFTER target_winrate_max;

CREATE INDEX idx_hand_started_at ON game_hand (started_at);
CREATE INDEX idx_session_started_at ON game_session (started_at);
CREATE INDEX idx_session_synthetic ON game_session (is_synthetic);
CREATE INDEX idx_play_created_at ON play_record (created_at);
CREATE INDEX idx_audit_created_at ON control_audit (created_at);
CREATE INDEX idx_audit_action_time ON control_audit (action, created_at);
CREATE INDEX idx_alert_created_at ON distribution_alert (created_at);
CREATE INDEX idx_user_created_at ON app_user (created_at);
CREATE INDEX idx_user_status ON app_user (status);
