-- 平台化 P0：游戏目录 game_catalog 归并
-- 背景：目录种子分散在 V14（初始条目）、V15/V16/V17（lottery/roulette/mahjong 改状态）、
--       V18（blackjack/baccarat/holdem 新增）、V19/V20（baccarat/holdem 再次改状态），
--       且早期条目曾以 coming_soon = 1 预占位，后续逐个 UPDATE 放开。
-- 本迁移做三件事，全部幂等：
--   1. 以统一口径补齐 8 个游戏条目（fresh 库或异常环境下缺行时生效）；
--   2. 把所有已上线游戏的 coming_soon 归零（后台不可编辑该字段，仅此处维护）；
--   3. 修正 enabled = 0 AND coming_soon = 0 的“死条目”，使其重新可见。
-- 说明：enabled、min_bet、max_bet、max_payout 由后台 GamesTab 维护，本迁移不覆盖。

-- 1. 统一补齐条目（已存在则跳过，不覆盖运营配置）
INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'ddzz', '经典斗地主', 'CARD', '/', '三人经典叫分斗地主，支持快速匹配、好友房与人机练习', 1, 0, 1, 100, 100000, 10, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'ddzz');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'slot', '幸运老虎机', 'SLOT', '/games/slot', '3×3 五线经典老虎机，百搭王冠连线即奖，公平种子可验证', 1, 0, 10, 500, 100000, 20, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'slot');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'lottery', '幸运双色球', 'LOTTERY', '/games/lottery', '每 5 分钟一期，6 红 1 蓝选号冲击奖池，开售前公示公平种子哈希', 1, 0, 10, 500, 500000, 30, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'lottery');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'roulette', '幸运轮盘', 'ROULETTE', '/games/roulette', '欧式单零 37 格百人同屏定时场，红黑大小单号实时押注与路单走势', 1, 0, 10, 1000, 100000, 40, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'roulette');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'mahjong', '欢乐麻将', 'MAHJONG', '/games/mahjong', '四人经典推倒胡（108 张万条筒），支持快速匹配、好友房与人机补位', 1, 0, 1, 100, 100000, 50, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'mahjong');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'blackjack', '经典 21 点', 'BLACKJACK', '/games/blackjack', '单副 52 张标准 21 点，支持要牌/停牌/双倍，BlackJack 3:2 赔付，种子可验证', 1, 0, 10, 500, 100000, 60, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'blackjack');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'baccarat', '经典百家乐', 'BACCARAT', '/games/baccarat', '八副牌免佣经典百家乐，支持庄/闲/和与对子多区投注、珠盘路与大路走势，公平种子可验证', 1, 0, 10, 1000, 100000, 70, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'baccarat');

INSERT INTO game_catalog (game_code, name, category, route_path, description, enabled, coming_soon, min_bet, max_bet, max_payout, sort_no, updated_at)
SELECT 'holdem', '德州扑克', 'HOLDEM', '/games/holdem', '经典单挑德州扑克（翻牌/转牌/河牌四街下注），支持过牌、加注、重注与弃牌，七选五精准比牌与种子可验证', 1, 0, 10, 500, 100000, 80, NOW()
WHERE NOT EXISTS (SELECT 1 FROM game_catalog WHERE game_code = 'holdem');

-- 2. 已上线游戏不再显示“敬请期待”
UPDATE game_catalog
SET coming_soon = 0,
    updated_at  = NOW()
WHERE game_code IN ('ddzz', 'slot', 'lottery', 'roulette', 'mahjong', 'blackjack', 'baccarat', 'holdem')
  AND coming_soon = 1;

-- 3. 修正死条目：既未开放也不是敬请期待，说明状态自相矛盾
UPDATE game_catalog
SET enabled    = 1,
    updated_at = NOW()
WHERE game_code IN ('ddzz', 'slot', 'lottery', 'roulette', 'mahjong', 'blackjack', 'baccarat', 'holdem')
  AND enabled = 0
  AND coming_soon = 0;
