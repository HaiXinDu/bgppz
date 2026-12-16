-- 高频查询覆盖索引与复合索引（加速排行榜、大厅动态、财务汇总、分布监控、流水与充值审核分页）

-- 1. 排行榜（日/周净收益）与大厅中奖动态覆盖索引
CREATE INDEX idx_coin_time_game_user_delta
    ON coin_ledger (created_at, game_code, user_id, delta);

CREATE INDEX idx_coin_time_id_src_delta_game
    ON coin_ledger (created_at, id, source, delta, game_code);

-- 2. 按用户+游戏筛选钱包流水（避免 filesort）
CREATE INDEX idx_coin_user_game_time_id
    ON coin_ledger (user_id, game_code, created_at, id);

-- 3. 后台按游戏财务汇总覆盖索引
CREATE INDEX idx_coin_game_src_user_delta
    ON coin_ledger (game_code, source, user_id, delta);

-- 4. 后台趋势与分布监控覆盖索引
CREATE INDEX idx_session_time_synth_user_wr
    ON game_session (started_at, is_synthetic, user_id, expected_winrate);

-- 5. 手工充值审核汇总与分页索引
CREATE INDEX idx_recharge_apply_status_rev_coin
    ON recharge_application (status, reviewed_at, coin);

CREATE INDEX idx_recharge_apply_user_status
    ON recharge_application (user_id, status);

-- 6. 用户状态筛选分页索引
CREATE INDEX idx_user_status_time_id
    ON app_user (status, created_at, id);
