CREATE TABLE game_round_rule (
    game_code VARCHAR(32) NOT NULL,
    round_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    rules_hash CHAR(64) NOT NULL,
    rules_json JSON NOT NULL,
    max_payout INT NOT NULL,
    created_at DATETIME NOT NULL,
    PRIMARY KEY (game_code, round_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Range scans for lobby payouts and daily / weekly net totals.
CREATE INDEX idx_coin_time_id ON coin_ledger (created_at, id);

CREATE TABLE mahjong_table_snapshot (
    table_id BIGINT PRIMARY KEY,
    state_json JSON NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    KEY idx_mahjong_snapshot_time (updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
