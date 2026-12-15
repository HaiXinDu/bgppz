package com.wz.mahjong;

import com.wz.score.game.rules.RoundRules;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class MahjongService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    public static final String GAME_CODE = GameCodes.MAHJONG;
    private static final Logger log = LoggerFactory.getLogger(MahjongService.class);
    private static final List<Integer> DEFAULT_BASES = List.of(1, 2, 5, 10, 20, 50, 100);
    private static final long BOT_DELAY_MS = 700L;
    private static final long IDLE_TABLE_MS = 30 * 60_000L;

    private static final String[] BOT_NAMES = {"南风客", "筒子王", "万字仙", "条子侠"};

    private final MahjongRepository repository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private final MahjongBroadcaster broadcaster;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Map<Long, MahjongTable> tables = new ConcurrentHashMap<>();
    private final Map<String, Long> roomCodeIndex = new ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    private MahjongSnapshots snapshots;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private BotPersonaProvider botPersonaProvider;

    public void setBotPersonaProvider(BotPersonaProvider botPersonaProvider) {
        this.botPersonaProvider = botPersonaProvider;
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void recover() {
        for (MahjongTable table : snapshots.restore(System.currentTimeMillis() - IDLE_TABLE_MS)) {
            if (roomCodeIndex.putIfAbsent(table.roomCode(), table.id()) == null) {
                tables.put(table.id(), table);
            }
        }
    }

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
            return viewFor(existing.table(), userId);
        }

        for (MahjongTable candidate : tables.values()) {
            if (!candidate.matchable() || !"WAITING".equals(candidate.status()) || candidate.baseScore() != baseScore) {
                continue;
            }
            synchronized (candidate) {
                if ("WAITING".equals(candidate.status()) && candidate.firstFreeSeat().isPresent()) {
                    sitHuman(candidate, userId, nickname, true);
                    if (candidate.allReady()) {
                        startNewRound(candidate, cfg.maxPayout());
                    }
                    pushAllHumans(candidate);
                    return viewFor(candidate, userId);
                }
            }
        }

        MahjongTable created = createTable(baseScore, true, false);
        synchronized (created) {
            sitHuman(created, userId, nickname, true);
            pushAllHumans(created);
            return viewFor(created, userId);
        }
    }

    public MahjongTableView createFriendRoom(long userId, String nickname, int baseScore) {
        requireEnabledAndValidateBase(baseScore);
        ensureHumanBalance(userId, baseScore);

        OptionalSeatExisting existing = findHumanSeatedTable(userId);
        if (existing != null) {
            return viewFor(existing.table(), userId);
        }

        MahjongTable table = createTable(baseScore, false, false);
        synchronized (table) {
            sitHuman(table, userId, nickname, true);
            pushAllHumans(table);
            return viewFor(table, userId);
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
                return viewFor(table, userId);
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
                startNewRound(table, cfg.maxPayout());
            }
            pushAllHumans(table);
            return viewFor(table, userId);
        }
    }

    public MahjongTableView startPractice(long userId, String nickname, int baseScore) {
        GameConfig cfg = requireEnabledAndValidateBase(baseScore);

        OptionalSeatExisting existing = findHumanSeatedTable(userId);
        if (existing != null) {
            return viewFor(existing.table(), userId);
        }

        MahjongTable table = createTable(baseScore, false, true);
        synchronized (table) {
            sitHuman(table, userId, nickname, true);
            fillRemainingWithBots(table);
            startNewRound(table, cfg.maxPayout());
            pushAllHumans(table);
            return viewFor(table, userId);
        }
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
            startNewRound(table, cfg.maxPayout());
            pushAllHumans(table);
            return viewFor(table, userId);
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
                startNewRound(table, cfg.maxPayout());
            }
            pushAllHumans(table);
            return viewFor(table, userId);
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
                // 对局中离开由机器人接管该座位完成本局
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
            return viewFor(table, userId);
        }
    }

    public MahjongTableView findActiveTableForUser(long userId) {
        OptionalSeatExisting existing = findHumanSeatedTable(userId);
        if (existing == null) {
            return null;
        }
        synchronized (existing.table()) {
            return viewFor(existing.table(), userId);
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
            afterAction(table);
            return viewFor(table, userId);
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
            afterAction(table);
            return viewFor(table, userId);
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
            afterAction(table);
            return viewFor(table, userId);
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
            afterAction(table);
            return viewFor(table, userId);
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
                boolean changed = driveSingleStep(table, game, nowMs);
                if (changed) {
                    table.touch(nowMs);
                    afterAction(table);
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

    private boolean driveSingleStep(MahjongTable table, MahjongGameState game, long nowMs) {
        if ("SETTLED".equals(game.phase())) {
            return true;
        }
        if ("CLAIMING".equals(game.phase())) {
            boolean acted = false;
            for (Integer seatNo : List.copyOf(game.pendingSeats())) {
                MahjongSeat seat = table.seat(seatNo);
                if (seat.robot() && nowMs - game.lastActionAtMs() >= botDelayFor(seat, game.lastActionAtMs(), seatNo)) {
                    String action = MahjongBot.decideClaim(game, seatNo, game.pendingActionsOf(seatNo));
                    game.submitClaim(seatNo, action, nowMs);
                    acted = true;
                    break;
                }
            }
            if (!acted && nowMs >= game.turnDeadlineMs()) {
                game.resolveTimedOutClaims(nowMs);
                return true;
            }
            return acted;
        }

        if ("PLAYING".equals(game.phase())) {
            int seatNo = game.currentSeat();
            MahjongSeat seat = table.seat(seatNo);
            if (seat.robot() && nowMs - game.lastActionAtMs() >= botDelayFor(seat, game.lastActionAtMs(), seatNo)) {
                MahjongBot.TurnDecision decision = MahjongBot.decideTurn(game, seatNo);
                switch (decision.action()) {
                    case "ZIMO" -> game.zimo(seatNo, nowMs);
                    case "KONG" -> game.turnKong(seatNo, decision.tile(), nowMs);
                    default -> game.discard(seatNo, decision.tile(), nowMs);
                }
                return true;
            }
            if (!seat.robot() && nowMs >= game.turnDeadlineMs()) {
                int autoTile = game.firstAutoDiscardTile(seatNo);
                if (autoTile >= 0) {
                    game.discard(seatNo, autoTile, nowMs);
                    return true;
                }
            }
        }
        return false;
    }

    private void afterAction(MahjongTable table) {
        MahjongGameState game = table.game();
        if (game != null && "SETTLED".equals(game.phase()) && !table.settledPersisted()) {
            if (snapshots != null) {
                String before = MahjongSnapshots.encode(table);
                try {
                    snapshots.settle(table, () -> settleTableMatch(table, game));
                } catch (RuntimeException failure) {
                    // Keep a pending final action for the next tick, without applying scores twice.
                    try {
                        tables.replace(table.id(), table, MahjongSnapshots.decode(before));
                    } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                        failure.addSuppressed(ex);
                    }
                    throw failure;
                }
                broadcast(table);
                return;
            }
            settleTableMatch(table, game);
        }
        pushAllHumans(table);
    }

    private void settleTableMatch(MahjongTable table, MahjongGameState game) {
        table.setSettledPersisted(true);
        table.setStatus("SETTLED");

        int[] rawDeltas = game.deltas();
        int[] actualDeltas = new int[MahjongGameState.SEAT_COUNT];
        Integer winnerSeat = game.winnerSeat();

        // 机器人没有钱包，人机局按虚拟结算：不扣真人、也不给真人派真币，
        // 否则机器人虚拟输分会被当成真币凭空增发。
        boolean realMoneyMatch = !table.practice() && table.occupiedCount() == table.humanCount();
        if (realMoneyMatch && winnerSeat != null) {
            int winnerCollected = 0;
            for (int s = 0; s < MahjongGameState.SEAT_COUNT; s++) {
                if (s == winnerSeat || rawDeltas[s] >= 0) {
                    continue;
                }
                int loss = -rawDeltas[s];
                MahjongSeat loser = table.seat(s);
                if (loser.occupied() && !loser.robot()) {
                    int bal = coinLedger.balanceOf(loser.userId());
                    int charge = Math.min(loss, Math.max(0, bal));
                    if (charge > 0) {
                        coinLedger.debit(loser.userId(), charge, GAME_CODE,
                                "mj:" + game.matchId() + ":lose:" + s, "GAME_BET",
                                "欢乐麻将 " + table.roomCode() + " 负分结算");
                    }
                    actualDeltas[s] = -charge;
                    winnerCollected += charge;
                } else {
                    actualDeltas[s] = -loss;
                    winnerCollected += loss;
                }
            }
            int cappedWin = game.maxPayout() > 0 ? Math.min(winnerCollected, game.maxPayout()) : winnerCollected;
            actualDeltas[winnerSeat] = cappedWin;
            MahjongSeat winner = table.seat(winnerSeat);
            if (winner.occupied() && !winner.robot() && cappedWin > 0) {
                coinLedger.credit(winner.userId(), cappedWin, GAME_CODE,
                        "mj:" + game.matchId() + ":win:" + winnerSeat, "GAME_WIN",
                        "欢乐麻将 " + table.roomCode() + " 胡牌派奖");
            }
        } else {
            System.arraycopy(rawDeltas, 0, actualDeltas, 0, MahjongGameState.SEAT_COUNT);
        }

        for (int s = 0; s < MahjongGameState.SEAT_COUNT; s++) {
            table.seat(s).addScore(actualDeltas[s]);
            table.seat(s).setReady(table.seat(s).robot());
        }

        if (winnerSeat != null) {
            table.setDealerSeat(winnerSeat);
        }

        String fanSummary = String.join(" · ", game.fanNames());
        LocalDateTime endedAt = game.endedAt() == null ? LocalDateTime.now() : game.endedAt();
        List<Map<String, Object>> playerSummaries = new ArrayList<>();
        List<MahjongRepository.MahjongPlayerRecord> playerRecords = new ArrayList<>();
        for (int s = 0; s < MahjongGameState.SEAT_COUNT; s++) {
            MahjongSeat seat = table.seat(s);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("seat", s);
            item.put("userId", seat.userId());
            item.put("nickname", seat.nickname());
            item.put("robot", seat.robot());
            item.put("delta", actualDeltas[s]);
            playerSummaries.add(item);

            if (seat.occupied() && !seat.robot()) {
                playerRecords.add(new MahjongRepository.MahjongPlayerRecord(
                        idGenerator.nextId(),
                        game.matchId(),
                        seat.userId(),
                        table.roomCode(),
                        s,
                        table.practice(),
                        table.baseScore(),
                        game.winType(),
                        fanSummary,
                        winnerSeat != null && winnerSeat == s,
                        actualDeltas[s],
                        endedAt));
            }
        }

        try {
            repository.saveMatch(new MahjongRepository.MahjongMatchRecord(
                    game.matchId(),
                    table.id(),
                    table.roomCode(),
                    game.roundNo(),
                    table.practice(),
                    table.baseScore(),
                    game.dealerSeat(),
                    winnerSeat,
                    game.loserSeat(),
                    game.winType(),
                    fanSummary,
                    game.multiplier(),
                    game.serverSeed(),
                    game.seedCommit(),
                    objectMapper.writeValueAsString(playerSummaries),
                    game.startedAt(),
                    endedAt), playerRecords);
        } catch (Exception e) {
            throw new IllegalStateException("落库麻将对局失败 " + game.matchId(), e);
        }
    }

    private void startNewRound(MahjongTable table, int maxPayout) {
        long matchId = idGenerator.nextId();
        var rules = roundRules.start(GAME_CODE, matchId, maxPayout);
        int roundNo = table.nextRound();
        String seed = ProvableRandom.newServerSeed();
        MahjongGameState game = MahjongGameState.deal(
                matchId, roundNo, table.baseScore(), maxPayout,
                table.dealerSeat(), seed, System.currentTimeMillis());
        game.setEasyBots("EASY".equals(rules.values().required("botDifficulty").asText()));
        table.setGame(game);
        table.setSettledPersisted(false);
        table.setStatus("PLAYING");
        table.touch(System.currentTimeMillis());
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
        if (snapshots != null) snapshots.delete(table.id());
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

    private long botDelayFor(MahjongSeat seat, long lastActionAtMs, int seatNo) {
        if (!seat.disguised()) {
            return BOT_DELAY_MS;
        }
        return 950L + Math.floorMod(lastActionAtMs * 31L + seatNo * 97L, 1250L);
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
        free.sit(botId, persona.get().nickname(), true, true, true);
        table.touch(nowMs);
        if (table.allReady()) {
            GameConfig cfg = currentConfig();
            if (cfg.enabled() && !cfg.comingSoon()) {
                startNewRound(table, cfg.maxPayout());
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
                    }
                }
                seat.sit(-((long) seat.no() + 1L + (table.id() % 10000) * 10),
                        nickname, true, true, seatDisguised);
                botIdx++;
            } else if (!seat.robot()) {
                seat.setReady(true);
            }
        }
    }

    private void pushAllHumans(MahjongTable table) {
        if (snapshots != null) snapshots.save(table);
        broadcast(table);
    }

    private void broadcast(MahjongTable table) {
        for (MahjongSeat seat : table.seats()) {
            if (seat.occupied() && !seat.robot()) {
                broadcaster.sendToUser(seat.userId(), viewFor(table, seat.userId()));
            }
        }
    }

    private MahjongTableView viewFor(MahjongTable table, long viewerUserId) {
        MahjongSeat mySeatObj = table.findSeatByUserId(viewerUserId).orElse(null);
        int mySeat = mySeatObj == null ? -1 : mySeatObj.no();
        MahjongGameState game = table.game();
        boolean settled = game != null && "SETTLED".equals(game.phase());

        List<SeatView> seatViews = new ArrayList<>(MahjongGameState.SEAT_COUNT);
        int[] deltas = game == null ? new int[MahjongGameState.SEAT_COUNT] : game.deltas();
        for (int s = 0; s < MahjongGameState.SEAT_COUNT; s++) {
            MahjongSeat seat = table.seat(s);
            List<String> handCodes = List.of();
            int handSize = 0;
            List<MeldView> melds = List.of();
            List<String> discards = List.of();
            if (game != null) {
                handSize = game.handSize(s);
                if (s == mySeat || settled) {
                    handCodes = game.handList(s).stream().map(MahjongTile::toCode).toList();
                }
                melds = game.meldsOf(s).stream()
                        .map(m -> new MeldView(m.type(), MahjongTile.toCode(m.tile()), m.fromSeat()))
                        .toList();
                discards = game.discardsOf(s).stream().map(MahjongTile::toCode).toList();
            }
            seatViews.add(new SeatView(
                    s,
                    seat.occupied(),
                    seat.nickname(),
                    !seat.disguised() && seat.robot(),
                    seat.ready(),
                    seat.score(),
                    handSize,
                    handCodes,
                    melds,
                    discards,
                    deltas[s]));
        }

        List<String> pendingActions = List.of();
        List<String> legalKongs = List.of();
        List<String> tingList = List.of();
        boolean canZimo = false;
        String lastDrawnCode = null;
        if (game != null && mySeat >= 0) {
            if ("CLAIMING".equals(game.phase())) {
                pendingActions = List.copyOf(game.pendingActionsOf(mySeat));
            }
            if ("PLAYING".equals(game.phase()) && game.currentSeat() == mySeat) {
                canZimo = game.canZimo(mySeat);
                legalKongs = game.legalTurnKongs(mySeat).stream().map(MahjongTile::toCode).toList();
                if (game.lastDrawnTile() != null) {
                    lastDrawnCode = MahjongTile.toCode(game.lastDrawnTile());
                }
            }
            int expected13 = 13 - game.meldsOf(mySeat).size() * 3;
            if (game.handSize(mySeat) == expected13) {
                tingList = MahjongRules.tingTiles(game.handCounts(mySeat), game.meldsOf(mySeat))
                        .stream().map(MahjongTile::toCode).toList();
            }
        }

        Integer myCoin = coinLedger.balanceOf(viewerUserId);
        return new MahjongTableView(
                String.valueOf(table.id()),
                table.roomCode(),
                table.status(),
                table.baseScore(),
                table.practice(),
                table.roundNo(),
                mySeat,
                table.dealerSeat(),
                game == null ? null : String.valueOf(game.matchId()),
                game == null ? "WAITING" : game.phase(),
                game == null ? -1 : game.currentSeat(),
                game == null ? 0 : game.wallRemaining(),
                lastDrawnCode,
                game == null ? null : game.lastDiscardSeat(),
                game == null || game.lastDiscardTile() == null ? null : MahjongTile.toCode(game.lastDiscardTile()),
                canZimo,
                legalKongs,
                pendingActions,
                tingList,
                game == null ? null : game.winnerSeat(),
                game == null ? null : game.loserSeat(),
                game == null ? null : game.winType(),
                game == null ? List.of() : game.fanNames(),
                game == null ? 1 : game.multiplier(),
                game == null ? 0L : game.turnDeadlineMs(),
                System.currentTimeMillis(),
                game == null ? null : game.seedCommit(),
                settled ? game.serverSeed() : null,
                myCoin,
                seatViews);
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
