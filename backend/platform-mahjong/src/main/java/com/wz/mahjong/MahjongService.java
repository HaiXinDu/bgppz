package com.wz.mahjong;

import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import com.wz.score.game.rules.RoundRules;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 欢乐麻将门面服务：负责房间与座位编排、配置查询及后台管控，
 * 快照持久化/恢复委托给 {@link MahjongSnapshotCoordinator}，
 * 局内出牌/响应/机器人步进/结算落库委托给 {@link MahjongActionProcessor}。
 */
@Service
public class MahjongService {

    public static final String GAME_CODE = GameCodes.MAHJONG;
    private static final List<Integer> DEFAULT_BASES = List.of(1, 2, 5, 10, 20, 50, 100);
    private static final long IDLE_TABLE_MS = 30 * 60_000L;
    private static final String[] BOT_NAMES = {"南风客", "筒子王", "万字仙", "条子侠"};

    @Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);

    @Autowired
    private MahjongSnapshots snapshots;

    @Autowired(required = false)
    private BotPersonaProvider botPersonaProvider;

    private final MahjongRepository repository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private final MahjongBroadcaster broadcaster;

    private final Map<Long, MahjongTable> tables = new ConcurrentHashMap<>();
    private final Map<String, Long> roomCodeIndex = new ConcurrentHashMap<>();

    private final MahjongSnapshotCoordinator snapshotCoordinator;
    private final MahjongActionProcessor actionProcessor;

    public MahjongService(MahjongRepository repository,
                          GameCatalogRepository gameCatalogRepository,
                          CoinLedger coinLedger,
                          SnowflakeIdGenerator idGenerator,
                          MahjongBroadcaster broadcaster) {
        this.repository = repository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
        this.broadcaster = broadcaster;
        this.snapshotCoordinator = new MahjongSnapshotCoordinator(() -> this.snapshots);
        this.actionProcessor = new MahjongActionProcessor(
                repository, coinLedger, idGenerator, this.snapshotCoordinator, () -> this.roundRules);
    }

    public void setBotPersonaProvider(BotPersonaProvider botPersonaProvider) {
        this.botPersonaProvider = botPersonaProvider;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        snapshotCoordinator.recover(tables, roomCodeIndex, System.currentTimeMillis() - IDLE_TABLE_MS);
    }

    public MahjongConfigView config() {
        GameConfig cfg = currentConfig();
        List<Integer> presets = DEFAULT_BASES.stream()
                .filter(b -> b >= cfg.minBet() && b <= cfg.maxBet())
                .toList();
        if (presets.isEmpty()) {
            presets = List.of(cfg.minBet());
        }
        List<FanGuideItem> fans = List.of(
                new FanGuideItem("平胡", "0 番 (1×)", "4 组顺子/刻子 + 1 对将牌"),
                new FanGuideItem("门前清", "+1 番 (×2)", "无明碰/明杠，纯门清胡牌"),
                new FanGuideItem("自摸", "+1 番 (×2)", "自己摸牌胡牌，三家各付"),
                new FanGuideItem("杠上开花", "+1 番 (×2)", "杠后补牌直接胡牌"),
                new FanGuideItem("碰碰胡", "+2 番 (×4)", "全部由刻子/杠与将牌组成"),
                new FanGuideItem("七对", "+2 番 (×4)", "7 组两张相同对子"),
                new FanGuideItem("豪华七对", "+3 番 (×8)", "七对中含 4 张同牌"),
                new FanGuideItem("清一色", "+3 番 (×8)", "全副手牌与副露同一花色")
        );
        return new MahjongConfigView(
                cfg.gameCode(),
                cfg.name(),
                cfg.enabled() && !cfg.comingSoon(),
                cfg.minBet(),
                cfg.maxBet(),
                cfg.maxPayout(),
                presets,
                fans);
    }

    public List<WaitingTableSummary> waitingTables() {
        List<WaitingTableSummary> list = new ArrayList<>();
        for (MahjongTable table : tables.values()) {
            if ("WAITING".equals(table.status()) && table.matchable() && table.occupiedCount() < MahjongGameState.SEAT_COUNT) {
                list.add(new WaitingTableSummary(
                        String.valueOf(table.id()),
                        table.roomCode(),
                        table.baseScore(),
                        table.occupiedCount(),
                        table.humanCount()));
            }
        }
        return list;
    }

    public MahjongTableView quickJoin(long userId, String nickname, int baseScore) {
        GameConfig cfg = requireEnabledAndValidateBase(baseScore);
        ensureHumanBalance(userId, baseScore);

        OptionalSeatExisting existing = findHumanSeatedTable(userId);
        if (existing != null) {
            return actionProcessor.viewFor(existing.table(), userId);
        }

        for (MahjongTable candidate : tables.values()) {
            if (!candidate.matchable() || !"WAITING".equals(candidate.status()) || candidate.baseScore() != baseScore) {
                continue;
            }
            synchronized (candidate) {
                if ("WAITING".equals(candidate.status()) && candidate.firstFreeSeat().isPresent()) {
                    sitHuman(candidate, userId, nickname, true);
                    if (candidate.allReady()) {
                        actionProcessor.startNewRound(candidate, cfg.maxPayout());
                    }
                    pushAllHumans(candidate);
                    return actionProcessor.viewFor(candidate, userId);
                }
            }
        }

        MahjongTable created = createTable(baseScore, true, false);
        synchronized (created) {
            sitHuman(created, userId, nickname, true);
            pushAllHumans(created);
            return actionProcessor.viewFor(created, userId);
        }
    }

    public MahjongTableView createFriendRoom(long userId, String nickname, int baseScore) {
        requireEnabledAndValidateBase(baseScore);
        ensureHumanBalance(userId, baseScore);

        OptionalSeatExisting existing = findHumanSeatedTable(userId);
        if (existing != null) {
            return actionProcessor.viewFor(existing.table(), userId);
        }

        MahjongTable table = createTable(baseScore, false, false);
        synchronized (table) {
            sitHuman(table, userId, nickname, true);
            pushAllHumans(table);
            return actionProcessor.viewFor(table, userId);
        }
    }

    public MahjongTableView joinByCode(long userId, String nickname, String roomCode) {
        GameConfig cfg = currentConfig();
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "欢乐麻将暂未开放或正在维护");
        }
        String code = roomCode == null ? "" : roomCode.trim();
        Long tableId = roomCodeIndex.get(code);
        if (tableId == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "房间不存在或已关闭");
        }
        MahjongTable table = requireTable(tableId);
        synchronized (table) {
            OptionalSeatExisting already = findSeatOnTable(table, userId);
            if (already != null) {
                return actionProcessor.viewFor(table, userId);
            }
            if (!"WAITING".equals(table.status())) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "该牌桌已开局");
            }
            if (!table.practice()) {
                ensureHumanBalance(userId, table.baseScore());
            }
            cfg = requireEnabledAndValidateBase(table.baseScore());
            sitHuman(table, userId, nickname, true);
            if (table.allReady()) {
                actionProcessor.startNewRound(table, cfg.maxPayout());
            }
            pushAllHumans(table);
            return actionProcessor.viewFor(table, userId);
        }
    }

    public MahjongTableView startPractice(long userId, String nickname, int baseScore) {
        return startPractice(userId, nickname, baseScore, "HARD");
    }

    public MahjongTableView startPractice(long userId, String nickname, int baseScore, String level) {
        GameConfig cfg = requireEnabledAndValidateBase(baseScore);

        OptionalSeatExisting existing = findHumanSeatedTable(userId);
        if (existing != null) {
            return actionProcessor.viewFor(existing.table(), userId);
        }

        MahjongTable table = createTable(baseScore, false, true);
        table.setBotLevel(normalizeBotLevel(level));
        synchronized (table) {
            sitHuman(table, userId, nickname, true);
            fillRemainingWithBots(table);
            actionProcessor.startNewRound(table, cfg.maxPayout());
            pushAllHumans(table);
            return actionProcessor.viewFor(table, userId);
        }
    }

    private static String normalizeBotLevel(String level) {
        if (level == null || level.isBlank()) {
            return "HARD";
        }
        return switch (level.trim().toUpperCase()) {
            case "EASY" -> "EASY";
            case "NORMAL" -> "NORMAL";
            default -> "HARD";
        };
    }

    public MahjongTableView fillBotsAndStart(long tableId, long userId) {
        MahjongTable table = requireTable(tableId);
        GameConfig cfg = requireEnabledAndValidateBase(table.baseScore());
        synchronized (table) {
            requireSeat(table, userId);
            if (!"WAITING".equals(table.status())) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "牌桌已开局");
            }
            fillRemainingWithBots(table);
            actionProcessor.startNewRound(table, cfg.maxPayout());
            pushAllHumans(table);
            return actionProcessor.viewFor(table, userId);
        }
    }

    public MahjongTableView readyForNextRound(long tableId, long userId) {
        MahjongTable table = requireTable(tableId);
        GameConfig cfg = requireEnabledAndValidateBase(table.baseScore());
        synchronized (table) {
            MahjongSeat seat = requireSeat(table, userId);
            if (!"SETTLED".equals(table.status()) && !"WAITING".equals(table.status())) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "当前对局尚未结束");
            }
            if (!table.practice()) {
                ensureHumanBalance(userId, table.baseScore());
            }
            seat.setReady(true);
            for (MahjongSeat s : table.seats()) {
                if (s.occupied() && s.robot()) {
                    s.setReady(true);
                }
            }
            if (table.allReady()) {
                for (MahjongSeat s : table.seats()) {
                    if (s.occupied() && !s.robot() && !table.practice()) {
                        ensureHumanBalance(s.userId(), table.baseScore());
                    }
                }
                actionProcessor.startNewRound(table, cfg.maxPayout());
            }
            pushAllHumans(table);
            return actionProcessor.viewFor(table, userId);
        }
    }

    public void leave(long tableId, long userId) {
        MahjongTable table = tables.get(tableId);
        if (table == null) {
            return;
        }
        synchronized (table) {
            MahjongSeat seat = table.findSeatByUserId(userId).orElse(null);
            if (seat == null) {
                return;
            }
            if ("PLAYING".equals(table.status())) {
                seat.sit(-Math.abs(idGenerator.nextId()), "托管·" + seat.nickname(), true, true);
                pushAllHumans(table);
                return;
            }
            seat.clear();
            table.touch(System.currentTimeMillis());
            if (table.humanCount() == 0) {
                removeTable(table);
            } else {
                pushAllHumans(table);
            }
        }
    }

    public MahjongTableView tableView(long tableId, long userId) {
        MahjongTable table = requireTable(tableId);
        synchronized (table) {
            requireSeat(table, userId);
            return actionProcessor.viewFor(table, userId);
        }
    }

    public MahjongTableView findActiveTableForUser(long userId) {
        OptionalSeatExisting existing = findHumanSeatedTable(userId);
        if (existing == null) {
            return null;
        }
        synchronized (existing.table()) {
            return actionProcessor.viewFor(existing.table(), userId);
        }
    }

    public MahjongTableView discard(long tableId, long userId, String tileCode) {
        MahjongTable table = requireTable(tableId);
        int tile = MahjongTile.fromCode(tileCode);
        synchronized (table) {
            MahjongSeat seat = requireSeat(table, userId);
            MahjongGameState game = requireGame(table);
            long nowMs = System.currentTimeMillis();
            game.discard(seat.no(), tile, nowMs);
            table.touch(nowMs);
            actionProcessor.afterAction(table, tables, () -> broadcast(table));
            return actionProcessor.viewFor(table, userId);
        }
    }

    public MahjongTableView zimo(long tableId, long userId) {
        MahjongTable table = requireTable(tableId);
        synchronized (table) {
            MahjongSeat seat = requireSeat(table, userId);
            MahjongGameState game = requireGame(table);
            long nowMs = System.currentTimeMillis();
            game.zimo(seat.no(), nowMs);
            table.touch(nowMs);
            actionProcessor.afterAction(table, tables, () -> broadcast(table));
            return actionProcessor.viewFor(table, userId);
        }
    }

    public MahjongTableView kong(long tableId, long userId, String tileCode) {
        MahjongTable table = requireTable(tableId);
        int tile = MahjongTile.fromCode(tileCode);
        synchronized (table) {
            MahjongSeat seat = requireSeat(table, userId);
            MahjongGameState game = requireGame(table);
            long nowMs = System.currentTimeMillis();
            game.turnKong(seat.no(), tile, nowMs);
            table.touch(nowMs);
            actionProcessor.afterAction(table, tables, () -> broadcast(table));
            return actionProcessor.viewFor(table, userId);
        }
    }

    public MahjongTableView claim(long tableId, long userId, String action) {
        MahjongTable table = requireTable(tableId);
        synchronized (table) {
            MahjongSeat seat = requireSeat(table, userId);
            MahjongGameState game = requireGame(table);
            long nowMs = System.currentTimeMillis();
            game.submitClaim(seat.no(), action, nowMs);
            table.touch(nowMs);
            actionProcessor.afterAction(table, tables, () -> broadcast(table));
            return actionProcessor.viewFor(table, userId);
        }
    }

    public void tick() {
        long nowMs = System.currentTimeMillis();
        for (MahjongTable table : List.copyOf(tables.values())) {
            synchronized (table) {
                if (table.humanCount() == 0 && nowMs - table.lastActiveAtMs() > 60_000L) {
                    removeTable(table);
                    continue;
                }
                if (nowMs - table.lastActiveAtMs() > IDLE_TABLE_MS) {
                    removeTable(table);
                    continue;
                }
                MahjongGameState game = table.game();
                if (game == null || !"PLAYING".equals(table.status())) {
                    if (tryAutoFillWaitingTable(table, nowMs)) {
                        pushAllHumans(table);
                    }
                    continue;
                }
                boolean changed = actionProcessor.driveSingleStep(table, game, nowMs);
                if (changed) {
                    table.touch(nowMs);
                    actionProcessor.afterAction(table, tables, () -> broadcast(table));
                }
            }
        }
    }

    public List<MahjongRepository.MahjongPlayerRecord> myHistory(long userId, int limit) {
        return repository.recentByUser(userId, limit);
    }

    public List<MahjongRepository.MahjongMatchRecord> recentMatchesForAdmin(int limit) {
        return repository.recentMatches(limit);
    }

    public List<Map<String, Object>> onlineTablesForAdmin() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (MahjongTable table : tables.values()) {
            synchronized (table) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("tableId", String.valueOf(table.id()));
                row.put("roomCode", table.roomCode());
                row.put("status", table.status());
                row.put("roundNo", table.roundNo());
                row.put("baseScore", table.baseScore());
                row.put("practice", table.practice());
                row.put("humans", table.humanCount());
                row.put("occupied", table.occupiedCount());
                list.add(row);
            }
        }
        return list;
    }

    public void dissolveTable(long tableId) {
        MahjongTable table = tables.get(tableId);
        if (table == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "麻将牌桌不在线");
        }
        synchronized (table) {
            removeTable(table);
        }
    }

    private MahjongTable createTable(int baseScore, boolean matchable, boolean practice) {
        long id = idGenerator.nextId();
        String code = generateRoomCode();
        MahjongTable table = new MahjongTable(id, code, baseScore, matchable, practice);
        tables.put(id, table);
        roomCodeIndex.put(code, id);
        return table;
    }

    private void removeTable(MahjongTable table) {
        snapshotCoordinator.delete(table.id());
        tables.remove(table.id());
        roomCodeIndex.remove(table.roomCode());
    }

    private String generateRoomCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            String candidate = String.format("%06d", ThreadLocalRandom.current().nextInt(100_000, 1_000_000));
            if (!roomCodeIndex.containsKey(candidate)) {
                return candidate;
            }
        }
        return String.valueOf(Math.abs(idGenerator.nextId()) % 900_000 + 100_000);
    }

    private void sitHuman(MahjongTable table, long userId, String nickname, boolean ready) {
        MahjongSeat free = table.firstFreeSeat()
                .orElseThrow(() -> new BizException(ErrorCode.TABLE_FULL, "麻将桌已满"));
        String safeName = (nickname == null || nickname.isBlank()) ? "玩家" + userId : nickname.trim();
        free.sit(userId, safeName, false, ready);
        table.touch(System.currentTimeMillis());
    }

    private boolean tryAutoFillWaitingTable(MahjongTable table, long nowMs) {
        if (!"WAITING".equals(table.status())
                || !table.matchable()
                || table.practice()
                || table.humanCount() == 0
                || table.occupiedCount() >= MahjongGameState.SEAT_COUNT) {
            return false;
        }
        if (botPersonaProvider == null || !botPersonaProvider.isTableDisguiseEnabled(GAME_CODE)) {
            return false;
        }
        if (nowMs - table.lastActiveAtMs() < 4000L) {
            return false;
        }
        MahjongSeat free = table.firstFreeSeat().orElse(null);
        if (free == null) {
            return false;
        }
        List<String> used = table.seats().stream()
                .filter(MahjongSeat::occupied)
                .map(MahjongSeat::nickname)
                .filter(n -> n != null && !n.isBlank())
                .toList();
        var persona = botPersonaProvider.pickForTable(GAME_CODE, used);
        if (persona.isEmpty()) {
            return false;
        }
        long botId = -((long) free.no() + 1L + (table.id() % 10000) * 10);
        free.sit(botId, persona.get().nickname(), true, true, true, persona.get().style());
        table.touch(nowMs);
        if (table.allReady()) {
            GameConfig cfg = currentConfig();
            if (cfg.enabled() && !cfg.comingSoon()) {
                actionProcessor.startNewRound(table, cfg.maxPayout());
            }
        }
        return true;
    }

    private void fillRemainingWithBots(MahjongTable table) {
        boolean disguise = !table.practice()
                && botPersonaProvider != null
                && botPersonaProvider.isTableDisguiseEnabled(GAME_CODE);
        int botIdx = 0;
        for (MahjongSeat seat : table.seats()) {
            if (!seat.occupied()) {
                String nickname = BOT_NAMES[botIdx % BOT_NAMES.length];
                boolean seatDisguised = false;
                String seatStyle = "NORMAL";
                if (disguise) {
                    List<String> used = table.seats().stream()
                            .filter(MahjongSeat::occupied)
                            .map(MahjongSeat::nickname)
                            .filter(n -> n != null && !n.isBlank())
                            .toList();
                    var persona = botPersonaProvider.pickForTable(GAME_CODE, used);
                    if (persona.isPresent()) {
                        nickname = persona.get().nickname();
                        seatDisguised = true;
                        seatStyle = persona.get().style();
                    }
                }
                seat.sit(-((long) seat.no() + 1L + (table.id() % 10000) * 10),
                        nickname, true, true, seatDisguised, seatStyle);
                botIdx++;
            } else if (!seat.robot()) {
                seat.setReady(true);
            }
        }
    }

    private void pushAllHumans(MahjongTable table) {
        snapshotCoordinator.saveBeforeBroadcast(table, () -> broadcast(table));
    }

    private void broadcast(MahjongTable table) {
        for (MahjongSeat seat : table.seats()) {
            if (seat.occupied() && !seat.robot()) {
                broadcaster.sendToUser(seat.userId(), actionProcessor.viewFor(table, seat.userId()));
            }
        }
    }

    private GameConfig requireEnabledAndValidateBase(int baseScore) {
        GameConfig cfg = currentConfig();
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "欢乐麻将暂未开放或正在维护");
        }
        if (baseScore < cfg.minBet() || baseScore > cfg.maxBet()) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "底分必须在 " + cfg.minBet() + " ~ " + cfg.maxBet() + " 蛙币之间");
        }
        return cfg;
    }

    private void ensureHumanBalance(long userId, int baseScore) {
        int balance = coinLedger.balanceOf(userId);
        if (balance < baseScore) {
            throw new BizException(ErrorCode.INSUFFICIENT_COIN,
                    "蛙币不足，至少需要底分 " + baseScore + "，当前 " + balance);
        }
    }

    private GameConfig currentConfig() {
        return gameCatalogRepository.requireConfig(GAME_CODE);
    }

    private MahjongTable requireTable(long tableId) {
        MahjongTable table = tables.get(tableId);
        if (table == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "麻将牌桌不存在或已解散");
        }
        return table;
    }

    private MahjongSeat requireSeat(MahjongTable table, long userId) {
        return table.findSeatByUserId(userId)
                .orElseThrow(() -> new BizException(ErrorCode.FORBIDDEN, "你不在当前麻将桌中"));
    }

    private MahjongGameState requireGame(MahjongTable table) {
        MahjongGameState game = table.game();
        if (game == null) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "对局尚未开始");
        }
        return game;
    }

    private OptionalSeatExisting findHumanSeatedTable(long userId) {
        for (MahjongTable table : tables.values()) {
            OptionalSeatExisting found = findSeatOnTable(table, userId);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private OptionalSeatExisting findSeatOnTable(MahjongTable table, long userId) {
        return table.findSeatByUserId(userId)
                .filter(s -> !s.robot())
                .map(s -> new OptionalSeatExisting(table, s))
                .orElse(null);
    }

    private record OptionalSeatExisting(MahjongTable table, MahjongSeat seat) {
    }

    public record FanGuideItem(String name, String fan, String rule) {
    }

    public record MahjongConfigView(
            String gameCode,
            String name,
            boolean enabled,
            int minBet,
            int maxBet,
            int maxPayout,
            List<Integer> basePresets,
            List<FanGuideItem> fanGuide
    ) {
    }

    public record WaitingTableSummary(String tableId, String roomCode, int baseScore, int seated, int humans) {
    }

    public record MeldView(String type, String tile, int fromSeat) {
    }

    public record SeatView(
            int seat,
            boolean occupied,
            String nickname,
            boolean robot,
            boolean ready,
            int score,
            int handSize,
            List<String> hand,
            List<MeldView> melds,
            List<String> discards,
            int delta
    ) {
    }

    public record MahjongTableView(
            String tableId,
            String roomCode,
            String status,
            int baseScore,
            boolean practice,
            int roundNo,
            int mySeat,
            int dealerSeat,
            String matchId,
            String phase,
            int currentSeat,
            int wallRemaining,
            String lastDrawnTile,
            Integer lastDiscardSeat,
            String lastDiscardTile,
            boolean canZimo,
            List<String> legalKongs,
            List<String> pendingActions,
            List<String> tingTiles,
            Integer winnerSeat,
            Integer loserSeat,
            String winType,
            List<String> fanNames,
            int multiplier,
            long turnDeadlineMs,
            long serverTimeMs,
            String seedCommit,
            String serverSeed,
            Integer myCoin,
            List<SeatView> seats
    ) {
    }
}
