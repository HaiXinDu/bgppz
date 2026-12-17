package com.wz.bot;

import com.wz.auth.repo.UserRepository;
import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.common.bot.BotStyle;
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
import java.util.Comparator;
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
    // 未结束的多步对局与轮转顺序都由玩家池的同步方法维护。
    private final Map<Long, Set<String>> pendingHands = new HashMap<>();
    private final Map<Long, Long> lastPicked = new HashMap<>();
    private long pickSequence;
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
            String style = BotStyle.parse(profile == null ? null : profile.style()).name();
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
        onlineAssignments.keySet().removeIf(id -> !loaded.containsKey(id) || !loaded.get(id).active());
        // 启动时只恢复未完局的账号与游戏，实际操作仍由对应游戏服务校验。
        pendingHands.clear();
        jdbcTemplate.query("""
                SELECT b.user_id, 'blackjack' AS game_code FROM ai_bot_profile b
                  JOIN blackjack_hand h ON h.user_id = b.user_id AND h.status = 'PLAYING'
                UNION ALL
                SELECT b.user_id, 'holdem' AS game_code FROM ai_bot_profile b
                  JOIN holdem_hand h ON h.user_id = b.user_id AND h.status = 'PLAYING'
                """, rs -> {
            long userId = rs.getLong("user_id");
            if (loaded.containsKey(userId)) {
                trackHand(userId, rs.getString("game_code"), true);
            }
        });
        lastPicked.keySet().retainAll(loaded.keySet());
    }

    /** 保留未结算牌局和轮换期内的座位，人数允许时覆盖每个已开放游戏。 */
    public synchronized void syncOnlineRoster(AiPlayerConfig config) {
        syncOnlineRoster(config, System.currentTimeMillis());
    }

    synchronized void syncOnlineRoster(AiPlayerConfig config, long nowMs) {
        if (!config.enabled() || config.enabledGames().isEmpty() || config.targetOnline() <= 0) {
            onlineAssignments.clear();
            return;
        }
        ensureInitialized();
        Set<String> games = config.enabledGames();
        LocalDate today = LocalDate.now();
        List<BotAccount> eligible = new ArrayList<>();
        for (BotAccount bot : roster.values()) {
            Set<String> pending = pendingHands.get(bot.userId());
            if (bot.active() && !isExhaustedToday(bot.userId(), today)
                    && (pending == null || !Collections.disjoint(games, pending))) {
                eligible.add(bot);
            }
        }
        Collections.shuffle(eligible);
        eligible.sort(Comparator.comparingInt(bot -> {
            OnlineAssignment previous = onlineAssignments.get(bot.userId());
            if (pendingHands.containsKey(bot.userId())) {
                // 缩减在线目标时不要在不同未完局之间每轮随机切换。
                return previous != null && games.contains(previous.gameCode()) ? 0 : 1;
            }
            return previous != null && previous.nextRotateAtMs() > nowMs && games.contains(previous.gameCode())
                    ? 2 : 3;
        }));

        int desired = Math.min(config.targetOnline(), eligible.size());
        Map<String, Integer> loads = new HashMap<>();
        Map<Long, OnlineAssignment> next = new LinkedHashMap<>();
        for (int i = 0; i < desired; i++) {
            BotAccount bot = eligible.get(i);
            OnlineAssignment previous = onlineAssignments.get(bot.userId());
            String game = pendingGame(bot.userId(), games);
            boolean mustCover = games.size() - loads.size() >= desired - i;
            if (game == null && previous != null && games.contains(previous.gameCode())
                    && nowMs < previous.nextRotateAtMs() && (!mustCover || !loads.containsKey(previous.gameCode()))) {
                game = previous.gameCode();
            }
            if (game == null) {
                game = pickGameForBot(bot, games, loads);
            }
            OnlineAssignment assignment = previous != null && game.equals(previous.gameCode())
                    && nowMs < previous.nextRotateAtMs() ? previous
                    : new OnlineAssignment(bot.userId(), game, nowMs, nextRotateAt(nowMs));
            next.put(bot.userId(), assignment);
            loads.merge(game, 1, Integer::sum);
        }
        onlineAssignments.keySet().retainAll(next.keySet());
        onlineAssignments.putAll(next);
    }

    synchronized void trackHand(long userId, String gameCode, boolean playing) {
        if (playing) {
            pendingHands.computeIfAbsent(userId, id -> new LinkedHashSet<>()).add(gameCode);
        } else {
            Set<String> games = pendingHands.get(userId);
            if (games != null && games.remove(gameCode) && games.isEmpty()) {
                pendingHands.remove(userId);
            }
        }
    }

    // 旧版可能让同一账号同时留下两种未完局，优先完成已分配且仍开放的那一局。
    private String pendingGame(long userId, Set<String> allowed) {
        Set<String> pending = pendingHands.get(userId);
        if (pending == null) {
            return null;
        }
        OnlineAssignment current = onlineAssignments.get(userId);
        if (current != null && allowed.contains(current.gameCode()) && pending.contains(current.gameCode())) {
            return current.gameCode();
        }
        return pending.stream().filter(allowed::contains).findFirst().orElse(null);
    }

    public synchronized Map<Long, String> pendingHandsSnapshot() {
        Map<Long, String> snapshot = new LinkedHashMap<>();
        pendingHands.forEach((id, games) -> snapshot.put(id, pendingGame(id, games)));
        return Map.copyOf(snapshot);
    }

    synchronized int pendingHandCount() {
        return pendingHands.values().stream().mapToInt(Set::size).sum();
    }

    public List<BotAccount> allBots() {
        ensureInitialized();
        return roster.values().stream()
                .sorted((a, b) -> Long.compare(a.userId(), b.userId()))
                .toList();
    }

    public synchronized Map<Long, OnlineAssignment> onlineSnapshot() {
        return new LinkedHashMap<>(onlineAssignments);
    }

    public synchronized List<BotAccount> onlineBotsForGame(String gameCode) {
        ensureInitialized();
        LocalDate today = LocalDate.now();
        List<BotAccount> list = new ArrayList<>();
        for (OnlineAssignment assignment : onlineAssignments.values()) {
            if (gameCode.equals(assignment.gameCode())) {
                BotAccount bot = roster.get(assignment.userId());
                Set<String> pending = pendingHands.get(assignment.userId());
                if (bot != null && bot.active() && !isExhaustedToday(bot.userId(), today)
                        && (pending == null || pending.contains(gameCode))) {
                    list.add(bot);
                }
            }
        }
        return list;
    }

    /** 只选择当前游戏的在线玩家，续局优先，同组内轮流出手。 */
    public synchronized Optional<BotAccount> pickOnlineBot(String gameCode) {
        return pickOnlineBot(gameCode, Set.of());
    }

    synchronized Optional<BotAccount> pickOnlineBot(String gameCode, Set<Long> excluded) {
        Optional<BotAccount> picked = onlineBotsForGame(gameCode).stream()
                .filter(bot -> !excluded.contains(bot.userId()))
                .min(Comparator.comparing((BotAccount bot) -> !pendingHands.containsKey(bot.userId()))
                        .thenComparingLong(bot -> lastPicked.getOrDefault(bot.userId(), 0L))
                        .thenComparingLong(BotAccount::userId));
        picked.ifPresent(bot -> lastPicked.put(bot.userId(), ++pickSequence));
        return picked;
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
        return switchExhaustedAccount(exhaustedUserId, gameCode, minNeeded, Set.of());
    }

    synchronized Optional<BotAccount> switchExhaustedAccount(long exhaustedUserId, String gameCode,
                                                            int minNeeded, Set<Long> excluded) {
        ensureInitialized();
        LocalDate today = LocalDate.now();
        OnlineAssignment original = onlineAssignments.get(exhaustedUserId);
        if (original == null || !gameCode.equals(original.gameCode()) || pendingHands.containsKey(exhaustedUserId)) {
            return Optional.empty();
        }
        exhaustedOnDate.put(exhaustedUserId, today);
        onlineAssignments.remove(exhaustedUserId);

        List<BotAccount> replacements = new ArrayList<>();
        for (BotAccount bot : roster.values()) {
            if (!bot.active() || excluded.contains(bot.userId()) || pendingHands.containsKey(bot.userId())
                    || isExhaustedToday(bot.userId(), today)) {
                continue;
            }
            // 不调走其他游戏的在线玩家，也不因一次大额请求把其他玩家整天标为耗尽。
            OnlineAssignment assignment = onlineAssignments.get(bot.userId());
            if (assignment == null || gameCode.equals(assignment.gameCode())) {
                replacements.add(bot);
            }
        }
        Collections.shuffle(replacements);
        replacements.sort(Comparator.comparing((BotAccount bot) -> onlineAssignments.containsKey(bot.userId()))
                .thenComparing(bot -> !bot.preferredGames().contains(gameCode)));
        for (BotAccount candidate : replacements) {
            if (walletManager.tryEnsureFunds(candidate.userId(), minNeeded).isPresent()) {
                long nowMs = System.currentTimeMillis();
                onlineAssignments.putIfAbsent(candidate.userId(), new OnlineAssignment(
                        candidate.userId(), gameCode, nowMs, nextRotateAt(nowMs)));
                lastPicked.put(candidate.userId(), ++pickSequence);
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean isTableDisguiseEnabled(String gameCode) {
        AiPlayerConfig config = configRepository.get();
        return config.targetOnline() > 0 && config.disguiseTables() && config.isGameEnabled(gameCode);
    }

    @Override
    public synchronized Optional<Persona> pickForTable(String gameCode, Collection<String> excludedNicknames) {
        if (!isTableDisguiseEnabled(gameCode)) {
            return Optional.empty();
        }
        ensureInitialized();
        Set<String> excluded = excludedNicknames == null ? Set.of() : new HashSet<>(excludedNicknames);
        LocalDate today = LocalDate.now();
        List<BotAccount> candidates = new ArrayList<>();
        for (BotAccount bot : roster.values()) {
            OnlineAssignment assignment = onlineAssignments.get(bot.userId());
            if (bot.active() && !excluded.contains(bot.nickname()) && !pendingHands.containsKey(bot.userId())
                    && !isExhaustedToday(bot.userId(), today)
                    && (assignment == null || gameCode.equals(assignment.gameCode()))) {
                candidates.add(bot);
            }
        }
        Collections.shuffle(candidates);
        return candidates.stream()
                .min(Comparator.comparing((BotAccount bot) -> !onlineAssignments.containsKey(bot.userId()))
                        .thenComparing(bot -> !bot.preferredGames().contains(gameCode)))
                .map(bot -> new Persona(bot.userId(), bot.nickname(), bot.style()));
    }

    public synchronized BotAccount addCustomBot(String nickname, String style, List<String> preferredGames) {
        ensureInitialized();
        String safeName = nickname == null ? "" : nickname.trim();
        if (safeName.isEmpty() || safeName.length() > 24) {
            throw new BizException(ErrorCode.BAD_REQUEST, "AI 玩家昵称需为 1~24 个字符");
        }
        String normalizedStyle = BotStyle.parse(style).name();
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
        int toppedUp = 0;
        for (BotAccount bot : roster.values()) {
            if (!bot.active()) {
                continue;
            }
            if (coinLedger.balanceOf(bot.userId()) < properties.getMinBotBalance()) {
                if (walletManager.tryEnsureFunds(bot.userId(), properties.getMinBotBalance()).isPresent()) {
                    exhaustedOnDate.remove(bot.userId());
                    toppedUp++;
                }
            }
        }
        syncOnlineRoster(config);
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

    private String pickGameForBot(BotAccount bot, Set<String> games, Map<String, Integer> loads) {
        int min = games.stream().mapToInt(game -> loads.getOrDefault(game, 0)).min().orElseThrow();
        List<String> leastBusy = games.stream().filter(game -> loads.getOrDefault(game, 0) == min).toList();
        List<String> preferred = leastBusy.stream().filter(bot.preferredGames()::contains).toList();
        List<String> pool = preferred.isEmpty() ? leastBusy : preferred;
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

    private record ProfileRow(String style, String preferredGames, boolean active) {
    }
}
