package com.wz.bot;

import com.wz.auth.repo.UserRepository;
import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.common.exception.BizException;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI 模拟玩家池：维护伪装成真人的虚拟账号档案、动态在线队列与专用钱包额度调度。
 * 实现 BotPersonaProvider，为斗地主、麻将等多人牌桌提供自然昵称与风格。
 */
@Service
public class AiPlayerPoolService implements BotPersonaProvider {

    private static final Logger log = LoggerFactory.getLogger(AiPlayerPoolService.class);
    private static final Set<String> VALID_STYLES = Set.of("CONSERVATIVE", "NORMAL", "BOLD");

    private record SeedPersona(String username, String nickname, String style, List<String> preferredGames) {
    }

    private static final List<SeedPersona> DEFAULT_PERSONAS = List.of(
            new SeedPersona("ai_p01", "晚风拂柳", "NORMAL", List.of("ddzz", "mahjong", "slot", "roulette")),
            new SeedPersona("ai_p02", "阿杰爱打牌", "BOLD", List.of("ddzz", "holdem", "blackjack", "baccarat")),
            new SeedPersona("ai_p03", "橘子汽水", "CONSERVATIVE", List.of("slot", "lottery", "ddzz", "mahjong")),
            new SeedPersona("ai_p04", "老陈头", "NORMAL", List.of("mahjong", "ddzz", "lottery", "baccarat")),
            new SeedPersona("ai_p05", "南山客", "NORMAL", List.of("holdem", "blackjack", "roulette", "ddzz")),
            new SeedPersona("ai_p06", "七分熟", "BOLD", List.of("roulette", "baccarat", "slot", "holdem")),
            new SeedPersona("ai_p07", "小鱼儿_88", "CONSERVATIVE", List.of("lottery", "slot", "mahjong", "ddzz")),
            new SeedPersona("ai_p08", "清茶半盏", "CONSERVATIVE", List.of("mahjong", "ddzz", "blackjack", "lottery")),
            new SeedPersona("ai_p09", "北城以北", "NORMAL", List.of("holdem", "ddzz", "roulette", "baccarat")),
            new SeedPersona("ai_p10", "顺风顺水", "BOLD", List.of("baccarat", "roulette", "blackjack", "slot")),
            new SeedPersona("ai_p11", "阿浩", "NORMAL", List.of("ddzz", "holdem", "slot", "roulette")),
            new SeedPersona("ai_p12", "木子李", "CONSERVATIVE", List.of("lottery", "mahjong", "ddzz", "slot")),
            new SeedPersona("ai_p13", "月亮不睡", "NORMAL", List.of("blackjack", "holdem", "baccarat", "roulette")),
            new SeedPersona("ai_p14", "大橙子", "NORMAL", List.of("slot", "ddzz", "mahjong", "lottery")),
            new SeedPersona("ai_p15", "云淡风轻", "CONSERVATIVE", List.of("mahjong", "ddzz", "lottery", "blackjack")),
            new SeedPersona("ai_p16", "牌局常客", "BOLD", List.of("ddzz", "holdem", "baccarat", "blackjack")),
            new SeedPersona("ai_p17", "十三幺梦", "NORMAL", List.of("mahjong", "slot", "lottery", "ddzz")),
            new SeedPersona("ai_p18", "咖啡加冰", "NORMAL", List.of("blackjack", "roulette", "holdem", "slot")),
            new SeedPersona("ai_p19", "青禾", "CONSERVATIVE", List.of("lottery", "slot", "ddzz", "mahjong")),
            new SeedPersona("ai_p20", "山海皆可平", "BOLD", List.of("holdem", "baccarat", "roulette", "ddzz")),
            new SeedPersona("ai_p21", "Lucky周", "BOLD", List.of("roulette", "slot", "baccarat", "lottery")),
            new SeedPersona("ai_p22", "晚安好梦", "CONSERVATIVE", List.of("mahjong", "lottery", "slot", "ddzz")),
            new SeedPersona("ai_p23", "小满胜万全", "NORMAL", List.of("ddzz", "mahjong", "blackjack", "lottery")),
            new SeedPersona("ai_p24", "半糖去冰", "NORMAL", List.of("slot", "roulette", "baccarat", "ddzz")),
            new SeedPersona("ai_p25", "老王隔壁", "NORMAL", List.of("ddzz", "mahjong", "holdem", "lottery")),
            new SeedPersona("ai_p26", "林间小鹿", "CONSERVATIVE", List.of("slot", "lottery", "mahjong", "blackjack")),
            new SeedPersona("ai_p27", "一叶知秋", "NORMAL", List.of("holdem", "blackjack", "ddzz", "mahjong")),
            new SeedPersona("ai_p28", "星河滚烫", "BOLD", List.of("baccarat", "roulette", "holdem", "slot")),
            new SeedPersona("ai_p29", "不熬夜了", "CONSERVATIVE", List.of("ddzz", "slot", "lottery", "roulette")),
            new SeedPersona("ai_p30", "阿泽", "NORMAL", List.of("blackjack", "holdem", "ddzz", "baccarat")),
            new SeedPersona("ai_p31", "风起时", "NORMAL", List.of("mahjong", "roulette", "slot", "ddzz")),
            new SeedPersona("ai_p32", "春和景明", "CONSERVATIVE", List.of("lottery", "mahjong", "ddzz", "blackjack"))
    );

    public record BotAccount(long userId, String username, String nickname, String style,
                             List<String> preferredGames, boolean active) {
    }

    public record OnlineAssignment(long userId, String gameCode, long onlineSinceMs, long nextRotateAtMs) {
    }

    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final CoinLedger coinLedger;
    private final AiPlayerConfigRepository configRepository;
    private final AiPlayerProperties properties;
    private final AiPlayerWalletManager walletManager;

    private final AtomicBoolean initialized = new AtomicBoolean(false);
    private final Map<Long, BotAccount> roster = new ConcurrentHashMap<>();
    private final Map<Long, OnlineAssignment> onlineAssignments = new ConcurrentHashMap<>();
    private final Map<Long, LocalDate> exhaustedOnDate = new ConcurrentHashMap<>();

    @Autowired
    public AiPlayerPoolService(UserRepository userRepository,
                               JdbcTemplate jdbcTemplate,
                               CoinLedger coinLedger,
                               AiPlayerConfigRepository configRepository,
                               AiPlayerProperties properties,
                               AiPlayerWalletManager walletManager) {
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.coinLedger = coinLedger;
        this.configRepository = configRepository;
        this.properties = properties;
        this.walletManager = walletManager;
    }

    public AiPlayerPoolService(UserRepository userRepository,
                               JdbcTemplate jdbcTemplate,
                               CoinLedger coinLedger,
                               AiPlayerConfigRepository configRepository,
                               AiPlayerProperties properties) {
        this(userRepository, jdbcTemplate, coinLedger, configRepository, properties,
                new AiPlayerWalletManager(coinLedger, properties));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        try {
            ensureInitialized();
        } catch (RuntimeException e) {
            log.warn("AI 模拟玩家池初始化跳过: {}", e.getMessage());
        }
    }

    public synchronized void ensureInitialized() {
        if (initialized.get() && !roster.isEmpty()) {
            return;
        }
        Map<String, UserRepository.UserRow> existingByUsername = new HashMap<>();
        for (UserRepository.UserRow row : userRepository.findBots()) {
            if (row.username() != null) {
                existingByUsername.put(row.username(), row);
            }
        }

        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int created = 0;
        for (SeedPersona seed : DEFAULT_PERSONAS) {
            UserRepository.UserRow existing = existingByUsername.get(seed.username());
            long userId;
            if (existing == null) {
                if (userRepository.findByUsername(seed.username()).isPresent()) {
                    continue;
                }
                userId = userRepository.createBot(seed.username(), seed.nickname());
                int initialCoins = initialCoinsForStyle(seed.style());
                coinLedger.credit(userId, initialCoins, GameCodes.PLATFORM,
                        "bot:init:" + userId, "BOT_INIT", "AI模拟玩家初始筹码");
                created++;
            } else {
                userId = existing.id();
            }
            jdbcTemplate.update(
                    "INSERT IGNORE INTO ai_bot_profile (user_id, style, preferred_games, active, created_at, updated_at) "
                            + "VALUES (?, ?, ?, 1, ?, ?)",
                    userId, seed.style(), String.join(",", seed.preferredGames()), now, now);
        }

        reloadRoster();
        initialized.set(true);
        if (created > 0) {
            log.info("AI 模拟玩家池已初始化：新增 {} 名，总计 {} 名", created, roster.size());
        }
    }

    public synchronized void reloadRoster() {
        Map<Long, ProfileRow> profiles = new HashMap<>();
        jdbcTemplate.query(
                "SELECT user_id, style, preferred_games, active FROM ai_bot_profile",
                rs -> {
                    profiles.put(rs.getLong("user_id"), new ProfileRow(
                            rs.getString("style"),
                            rs.getString("preferred_games"),
                            rs.getBoolean("active")));
                });

        Map<Long, BotAccount> loaded = new LinkedHashMap<>();
        for (UserRepository.UserRow user : userRepository.findBots()) {
            if ("BANNED".equals(user.status())) {
                continue;
            }
            ProfileRow profile = profiles.get(user.id());
            String style = profile == null ? "NORMAL" : normalizeStyle(profile.style());
            List<String> preferred = profile == null
                    ? AiPlayerConfig.ALL_GAMES
                    : new ArrayList<>(AiPlayerConfig.parseGames(profile.preferredGames()));
            if (preferred.isEmpty()) {
                preferred = AiPlayerConfig.ALL_GAMES;
            }
            boolean active = profile == null || profile.active();
            loaded.put(user.id(), new BotAccount(
                    user.id(), user.username(), user.nickname(), style, List.copyOf(preferred), active));
        }
        roster.clear();
        roster.putAll(loaded);
        onlineAssignments.keySet().retainAll(loaded.keySet());
    }

    /**
     * 同步当前在线队列：围绕 targetOnline 自然波动，并定时让在线 AI 换游戏或短暂下线休息；
     * 自动过滤掉当日专用钱包额度已耗尽且余额不足的 AI 账号。
     */
    public synchronized void syncOnlineRoster(AiPlayerConfig config) {
        ensureInitialized();
        if (!config.enabled() || config.enabledGames().isEmpty() || config.targetOnline() <= 0) {
            onlineAssignments.clear();
            return;
        }
        long nowMs = System.currentTimeMillis();
        Set<String> enabledGames = config.enabledGames();
        LocalDate today = LocalDate.now();

        List<Long> toRemove = new ArrayList<>();
        for (Map.Entry<Long, OnlineAssignment> entry : onlineAssignments.entrySet()) {
            BotAccount bot = roster.get(entry.getKey());
            OnlineAssignment current = entry.getValue();
            if (bot == null || !bot.active() || isExhaustedToday(bot.userId(), today)
                    || !enabledGames.contains(current.gameCode())) {
                toRemove.add(entry.getKey());
                continue;
            }
            if (nowMs >= current.nextRotateAtMs()) {
                if (ThreadLocalRandom.current().nextInt(100) < 35) {
                    toRemove.add(entry.getKey());
                } else {
                    String nextGame = pickGameForBot(bot, enabledGames);
                    onlineAssignments.put(bot.userId(), new OnlineAssignment(
                            bot.userId(), nextGame, current.onlineSinceMs(), nextRotateAt(nowMs)));
                }
            }
        }
        toRemove.forEach(onlineAssignments::remove);

        List<BotAccount> activeBots = roster.values().stream()
                .filter(BotAccount::active)
                .filter(bot -> !isExhaustedToday(bot.userId(), today))
                .toList();
        int maxPossible = activeBots.size();
        int desired = Math.min(config.targetOnline(), maxPossible);
        if (desired >= 4 && !onlineAssignments.isEmpty()) {
            int jitter = ThreadLocalRandom.current().nextInt(-1, 2);
            desired = Math.max(1, Math.min(maxPossible, desired + jitter));
        }

        while (onlineAssignments.size() > desired) {
            List<Long> ids = new ArrayList<>(onlineAssignments.keySet());
            onlineAssignments.remove(ids.get(ThreadLocalRandom.current().nextInt(ids.size())));
        }

        if (onlineAssignments.size() < desired) {
            List<BotAccount> offline = new ArrayList<>();
            for (BotAccount bot : activeBots) {
                if (!onlineAssignments.containsKey(bot.userId())) {
                    offline.add(bot);
                }
            }
            Collections.shuffle(offline);
            for (BotAccount bot : offline) {
                if (onlineAssignments.size() >= desired) {
                    break;
                }
                String game = pickGameForBot(bot, enabledGames);
                onlineAssignments.put(bot.userId(), new OnlineAssignment(
                        bot.userId(), game, nowMs, nextRotateAt(nowMs)));
            }
        }
    }

    public List<BotAccount> allBots() {
        ensureInitialized();
        return roster.values().stream()
                .sorted((a, b) -> Long.compare(a.userId(), b.userId()))
                .toList();
    }

    public Map<Long, OnlineAssignment> onlineSnapshot() {
        return new LinkedHashMap<>(onlineAssignments);
    }

    public List<BotAccount> onlineBotsForGame(String gameCode) {
        ensureInitialized();
        LocalDate today = LocalDate.now();
        List<BotAccount> list = new ArrayList<>();
        for (OnlineAssignment assignment : onlineAssignments.values()) {
            if (gameCode.equals(assignment.gameCode())) {
                BotAccount bot = roster.get(assignment.userId());
                if (bot != null && bot.active() && !isExhaustedToday(bot.userId(), today)) {
                    list.add(bot);
                }
            }
        }
        return list;
    }

    public Optional<BotAccount> pickOnlineBot(String gameCode) {
        LocalDate today = LocalDate.now();
        List<BotAccount> candidates = onlineBotsForGame(gameCode);
        if (candidates.isEmpty()) {
            for (OnlineAssignment assignment : onlineAssignments.values()) {
                BotAccount bot = roster.get(assignment.userId());
                if (bot != null && bot.active() && !isExhaustedToday(bot.userId(), today)
                        && bot.preferredGames().contains(gameCode)) {
                    candidates.add(bot);
                }
            }
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(candidates.get(ThreadLocalRandom.current().nextInt(candidates.size())));
    }

    /**
     * 为多人棋牌自对弈挑选 {@code count} 名互不重复的活跃 AI 玩家（优先当日在线且偏好该游戏的账号）。
     */
    public List<BotAccount> pickOnlineBots(String gameCode, int count) {
        if (count <= 0) {
            return List.of();
        }
        ensureInitialized();
        LocalDate today = LocalDate.now();
        List<BotAccount> tier1 = new ArrayList<>(onlineBotsForGame(gameCode));
        Collections.shuffle(tier1);

        List<BotAccount> tier2 = new ArrayList<>();
        List<BotAccount> tier3 = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (BotAccount bot : tier1) {
            seen.add(bot.userId());
        }
        for (OnlineAssignment assignment : onlineAssignments.values()) {
            BotAccount bot = roster.get(assignment.userId());
            if (bot == null || !bot.active() || isExhaustedToday(bot.userId(), today) || !seen.add(bot.userId())) {
                continue;
            }
            if (bot.preferredGames().contains(gameCode)) {
                tier2.add(bot);
            } else {
                tier3.add(bot);
            }
        }
        for (BotAccount bot : roster.values()) {
            if (!bot.active() || isExhaustedToday(bot.userId(), today) || !seen.add(bot.userId())) {
                continue;
            }
            if (bot.preferredGames().contains(gameCode)) {
                tier2.add(bot);
            } else {
                tier3.add(bot);
            }
        }
        Collections.shuffle(tier2);
        Collections.shuffle(tier3);

        List<BotAccount> picked = new ArrayList<>(count);
        for (List<BotAccount> bucket : List.of(tier1, tier2, tier3)) {
            for (BotAccount bot : bucket) {
                picked.add(bot);
                if (picked.size() >= count) {
                    return picked;
                }
            }
        }
        return picked;
    }

    /**
     * 确保 AI 模拟玩家有足够虚拟筹码；若当日/总额度耗尽返回 empty，调用方可自动切换账号。
     */
    public OptionalInt tryEnsureBotFunds(long userId, int minNeeded) {
        return walletManager.tryEnsureFunds(userId, minNeeded);
    }

    public int ensureBotFunds(long userId, int minNeeded) {
        return walletManager.tryEnsureFunds(userId, minNeeded)
                .orElseThrow(() -> new BizException(ErrorCode.INSUFFICIENT_COIN, "AI 模拟玩家专用钱包额度已耗尽"));
    }

    /**
     * 当某个 AI 玩家余额不足且专用钱包额度耗尽时，立即将该账号下线休眠，
     * 并自动切换至另一个有可用余额或额度的 AI 账号顶替上线。
     */
    public synchronized Optional<BotAccount> switchExhaustedAccount(long exhaustedUserId,
                                                                    String gameCode,
                                                                    int minNeeded) {
        ensureInitialized();
        LocalDate today = LocalDate.now();
        exhaustedOnDate.put(exhaustedUserId, today);
        onlineAssignments.remove(exhaustedUserId);

        List<BotAccount> preferred = new ArrayList<>();
        List<BotAccount> fallback = new ArrayList<>();
        for (BotAccount bot : roster.values()) {
            if (!bot.active() || bot.userId() == exhaustedUserId || isExhaustedToday(bot.userId(), today)) {
                continue;
            }
            if (!walletManager.canPlay(bot.userId(), minNeeded)) {
                exhaustedOnDate.put(bot.userId(), today);
                onlineAssignments.remove(bot.userId());
                continue;
            }
            if (bot.preferredGames().contains(gameCode)) {
                preferred.add(bot);
            } else {
                fallback.add(bot);
            }
        }

        List<BotAccount> pool = !preferred.isEmpty() ? preferred : fallback;
        if (pool.isEmpty()) {
            return Optional.empty();
        }
        Collections.shuffle(pool);
        for (BotAccount candidate : pool) {
            if (walletManager.tryEnsureFunds(candidate.userId(), minNeeded).isPresent()) {
                long nowMs = System.currentTimeMillis();
                onlineAssignments.put(candidate.userId(), new OnlineAssignment(
                        candidate.userId(), gameCode, nowMs, nextRotateAt(nowMs)));
                log.debug("AI 账号 {} 余额与额度耗尽，已自动切换至 {} 参与 {}",
                        exhaustedUserId, candidate.nickname(), gameCode);
                return Optional.of(candidate);
            }
            exhaustedOnDate.put(candidate.userId(), today);
            onlineAssignments.remove(candidate.userId());
        }
        return Optional.empty();
    }

    @Override
    public boolean isTableDisguiseEnabled(String gameCode) {
        AiPlayerConfig config = configRepository.get();
        return config.enabled() && config.disguiseTables() && config.isGameEnabled(gameCode);
    }

    @Override
    public Optional<Persona> pickForTable(String gameCode, Collection<String> excludedNicknames) {
        ensureInitialized();
        Set<String> excluded = excludedNicknames == null ? Set.of() : new HashSet<>(excludedNicknames);

        List<BotAccount> preferred = new ArrayList<>();
        List<BotAccount> fallback = new ArrayList<>();
        for (BotAccount bot : roster.values()) {
            if (!bot.active() || excluded.contains(bot.nickname())) {
                continue;
            }
            OnlineAssignment assignment = onlineAssignments.get(bot.userId());
            if ((assignment != null && gameCode.equals(assignment.gameCode()))
                    || bot.preferredGames().contains(gameCode)) {
                preferred.add(bot);
            } else {
                fallback.add(bot);
            }
        }
        List<BotAccount> pool = !preferred.isEmpty() ? preferred : fallback;
        if (pool.isEmpty()) {
            return Optional.empty();
        }
        BotAccount chosen = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        return Optional.of(new Persona(chosen.userId(), chosen.nickname(), chosen.style()));
    }

    public synchronized BotAccount addCustomBot(String nickname, String style, List<String> preferredGames) {
        ensureInitialized();
        String safeName = nickname == null ? "" : nickname.trim();
        if (safeName.isEmpty() || safeName.length() > 24) {
            throw new BizException(ErrorCode.BAD_REQUEST, "AI 玩家昵称需为 1~24 个字符");
        }
        String normalizedStyle = normalizeStyle(style);
        Set<String> games = preferredGames == null || preferredGames.isEmpty()
                ? new LinkedHashSet<>(AiPlayerConfig.ALL_GAMES)
                : AiPlayerConfig.parseGames(String.join(",", preferredGames));
        if (games.isEmpty()) {
            games = new LinkedHashSet<>(AiPlayerConfig.ALL_GAMES);
        }

        String username = "ai_c" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long userId = userRepository.createBot(username, safeName);
        int initCoins = initialCoinsForStyle(normalizedStyle);
        coinLedger.credit(userId, initCoins, GameCodes.PLATFORM,
                "bot:init:" + userId, "BOT_INIT", "AI模拟玩家初始筹码");

        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update(
                "INSERT INTO ai_bot_profile (user_id, style, preferred_games, active, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 1, ?, ?)",
                userId, normalizedStyle, String.join(",", games), now, now);

        BotAccount created = new BotAccount(userId, username, safeName, normalizedStyle, List.copyOf(games), true);
        roster.put(userId, created);
        return created;
    }

    public synchronized void toggleBotActive(long userId, boolean active) {
        ensureInitialized();
        BotAccount existing = roster.get(userId);
        if (existing == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "AI 模拟玩家不存在");
        }
        jdbcTemplate.update(
                "UPDATE ai_bot_profile SET active = ?, updated_at = ? WHERE user_id = ?",
                active ? 1 : 0, Timestamp.valueOf(LocalDateTime.now()), userId);
        roster.put(userId, new BotAccount(
                existing.userId(), existing.username(), existing.nickname(),
                existing.style(), existing.preferredGames(), active));
        if (!active) {
            onlineAssignments.remove(userId);
        }
    }

    public synchronized int rebalanceAndTopup(AiPlayerConfig config) {
        ensureInitialized();
        onlineAssignments.clear();
        syncOnlineRoster(config);
        int toppedUp = 0;
        for (BotAccount bot : roster.values()) {
            if (!bot.active()) {
                continue;
            }
            if (coinLedger.balanceOf(bot.userId()) < properties.getMinBotBalance()) {
                if (walletManager.tryEnsureFunds(bot.userId(), properties.getMinBotBalance()).isPresent()) {
                    toppedUp++;
                }
            }
        }
        return toppedUp;
    }

    private boolean isExhaustedToday(long userId, LocalDate today) {
        LocalDate exhaustedDate = exhaustedOnDate.get(userId);
        if (exhaustedDate == null) {
            return false;
        }
        if (!today.equals(exhaustedDate)) {
            exhaustedOnDate.remove(userId);
            return false;
        }
        return true;
    }

    private String pickGameForBot(BotAccount bot, Set<String> enabledGames) {
        List<String> matching = bot.preferredGames().stream()
                .filter(enabledGames::contains)
                .toList();
        List<String> pool = matching.isEmpty() ? List.copyOf(enabledGames) : matching;
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    private long nextRotateAt(long nowMs) {
        return nowMs + ThreadLocalRandom.current().nextLong(120_000L, 420_000L);
    }

    private static int initialCoinsForStyle(String style) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        return switch (style) {
            case "BOLD" -> rng.nextInt(3800, 7200);
            case "CONSERVATIVE" -> rng.nextInt(1400, 3200);
            default -> rng.nextInt(2200, 5000);
        };
    }

    private static String normalizeStyle(String style) {
        if (style == null) {
            return "NORMAL";
        }
        String upper = style.trim().toUpperCase();
        return VALID_STYLES.contains(upper) ? upper : "NORMAL";
    }

    private record ProfileRow(String style, String preferredGames, boolean active) {
    }
}
