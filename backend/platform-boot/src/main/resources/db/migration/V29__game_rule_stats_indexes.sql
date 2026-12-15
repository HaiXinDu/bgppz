-- Version reporting groups snapshots by game and joins all four seats of a completed match.
CREATE INDEX idx_round_rule_game_version ON game_round_rule (game_code, version_no, round_id);
CREATE INDEX idx_mj_record_match_seat ON mahjong_player_record (match_id, seat_no);
