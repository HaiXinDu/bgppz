package com.wz.mahjong;

import com.wz.common.api.ErrorCode;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一局推倒胡的完整状态机：洗牌发牌、摸打、吃碰杠胡优先级仲裁、流局与番型结算。
 */
public final class MahjongGameState {

    public static final int SEAT_COUNT = 4;
    public static final long TURN_TIMEOUT_MS = 20_000L;
    public static final long CLAIM_TIMEOUT_MS = 12_000L;

    private final long matchId;
    private final int roundNo;
    private final int baseScore;
    private final int maxPayout;
    private final int dealerSeat;
    private final String serverSeed;
    private final String seedCommit;
    private final int[] wall;
    private int wallPos;

    private final int[][] hands = new int[SEAT_COUNT][MahjongTile.TYPE_COUNT];
    private final List<List<MahjongMeld>> melds = new ArrayList<>(SEAT_COUNT);
    private final List<List<Integer>> discards = new ArrayList<>(SEAT_COUNT);

    private String phase;
    private int currentSeat;
    private Integer lastDrawnTile;
    private Integer lastDiscardSeat;
    private Integer lastDiscardTile;
    private boolean justKonged;

    private final Map<Integer, Set<String>> pendingClaims = new LinkedHashMap<>();
    private final Map<Integer, String> submittedClaims = new LinkedHashMap<>();

    private Integer winnerSeat;
    private Integer loserSeat;
    private String winType;
    private List<String> fanNames = List.of();
    private int multiplier = 1;
    private int[] deltas = new int[SEAT_COUNT];
    private long turnDeadlineMs;
    private long lastActionAtMs;
    private final LocalDateTime startedAt;
    private LocalDateTime endedAt;

    private boolean easyBots;

    void setEasyBots(boolean easyBots) { this.easyBots = easyBots; }
    boolean easyBots() { return easyBots; }

    // Restore the immutable deal metadata without drawing or shuffling again.
    @com.fasterxml.jackson.annotation.JsonCreator
    private MahjongGameState(@com.fasterxml.jackson.annotation.JsonProperty("matchId") long matchId,
                             @com.fasterxml.jackson.annotation.JsonProperty("roundNo") int roundNo,
                             @com.fasterxml.jackson.annotation.JsonProperty("baseScore") int baseScore,
                             @com.fasterxml.jackson.annotation.JsonProperty("maxPayout") int maxPayout,
                             @com.fasterxml.jackson.annotation.JsonProperty("dealerSeat") int dealerSeat,
                             @com.fasterxml.jackson.annotation.JsonProperty("serverSeed") String serverSeed,
                             @com.fasterxml.jackson.annotation.JsonProperty("wall") int[] wall,
                             @com.fasterxml.jackson.annotation.JsonProperty("startedAt") LocalDateTime startedAt) {
        this.matchId = matchId;
        this.roundNo = roundNo;
        this.baseScore = baseScore;
        this.maxPayout = maxPayout;
        this.dealerSeat = dealerSeat;
        this.serverSeed = serverSeed;
        this.seedCommit = ProvableRandom.commit(serverSeed);
        this.wall = wall;
        this.startedAt = startedAt;
    }

    private MahjongGameState(long matchId, int roundNo, int baseScore, int maxPayout,
                             int dealerSeat, String serverSeed, int[] wall, long nowMs) {
        this(matchId, roundNo, baseScore, maxPayout, dealerSeat, serverSeed, wall, LocalDateTime.now());
        for (int s = 0; s < SEAT_COUNT; s++) {
            melds.add(new ArrayList<>());
            discards.add(new ArrayList<>());
        }
        for (int r = 0; r < 13; r++) {
            for (int s = 0; s < SEAT_COUNT; s++) {
                int seat = (dealerSeat + s) % SEAT_COUNT;
                hands[seat][wall[wallPos++]]++;
            }
        }
        int firstDraw = wall[wallPos++];
        hands[dealerSeat][firstDraw]++;
        this.lastDrawnTile = firstDraw;
        this.currentSeat = dealerSeat;
        this.phase = "PLAYING";
        this.lastActionAtMs = nowMs;
        this.turnDeadlineMs = nowMs + TURN_TIMEOUT_MS;
    }

    public static MahjongGameState deal(long matchId, int roundNo, int baseScore, int maxPayout,
                                        int dealerSeat, String serverSeed, long nowMs) {
        int[] deck = new int[MahjongTile.DECK_SIZE];
        int idx = 0;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            for (int copy = 0; copy < 4; copy++) {
                deck[idx++] = t;
            }
        }
        ProvableRandom.Deriver deriver = ProvableRandom.deriver(serverSeed);
        String prefix = "mahjong:" + matchId + ":s:";
        for (int i = 0; i < deck.length - 1; i++) {
            int swapOffset = deriver.nextInt(prefix + i, deck.length - i);
            int j = i + swapOffset;
            int tmp = deck[i];
            deck[i] = deck[j];
            deck[j] = tmp;
        }
        return new MahjongGameState(matchId, roundNo, baseScore, maxPayout, dealerSeat, serverSeed, deck, nowMs);
    }

    public long matchId() { return matchId; }
    public int roundNo() { return roundNo; }
    public int baseScore() { return baseScore; }
    public int maxPayout() { return maxPayout; }
    public int dealerSeat() { return dealerSeat; }
    public String serverSeed() { return serverSeed; }
    public String seedCommit() { return seedCommit; }
    public int wallRemaining() { return wall.length - wallPos; }
    public String phase() { return phase; }
    public int currentSeat() { return currentSeat; }
    public Integer lastDrawnTile() { return lastDrawnTile; }
    public int lastDrawnTileOrMinusOne() { return lastDrawnTile == null ? -1 : lastDrawnTile; }
    public Integer lastDiscardSeat() { return lastDiscardSeat; }
    public Integer lastDiscardTile() { return lastDiscardTile; }
    public Integer winnerSeat() { return winnerSeat; }
    public Integer loserSeat() { return loserSeat; }
    public String winType() { return winType; }
    public List<String> fanNames() { return fanNames; }
    public int multiplier() { return multiplier; }
    public int[] deltas() { return deltas.clone(); }
    public long turnDeadlineMs() { return turnDeadlineMs; }
    public long lastActionAtMs() { return lastActionAtMs; }
    public LocalDateTime startedAt() { return startedAt; }
    public LocalDateTime endedAt() { return endedAt; }

    public int[] handCounts(int seat) {
        return hands[seat].clone();
    }

    public int handSize(int seat) {
        int sum = 0;
        for (int c : hands[seat]) {
            sum += c;
        }
        return sum;
    }

    public List<Integer> handList(int seat) {
        List<Integer> list = new ArrayList<>();
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            for (int c = 0; c < hands[seat][t]; c++) {
                list.add(t);
            }
        }
        return list;
    }

    public List<MahjongMeld> meldsOf(int seat) {
        return List.copyOf(melds.get(seat));
    }

    public List<Integer> discardsOf(int seat) {
        return List.copyOf(discards.get(seat));
    }

    public Set<String> pendingActionsOf(int seat) {
        if (!"CLAIMING".equals(phase) || submittedClaims.containsKey(seat)) {
            return Set.of();
        }
        Set<String> allowed = pendingClaims.get(seat);
        return allowed == null ? Set.of() : Set.copyOf(allowed);
    }

    public Set<Integer> pendingSeats() {
        if (!"CLAIMING".equals(phase)) {
            return Set.of();
        }
        Set<Integer> remaining = new LinkedHashSet<>(pendingClaims.keySet());
        remaining.removeAll(submittedClaims.keySet());
        return remaining;
    }

    public boolean canZimo(int seat) {
        return "PLAYING".equals(phase)
                && seat == currentSeat
                && MahjongRules.canWin(hands[seat], melds.get(seat));
    }

    public List<Integer> legalTurnKongs(int seat) {
        if (!"PLAYING".equals(phase) || seat != currentSeat || wallRemaining() <= 0) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>();
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (hands[seat][t] == 4) {
                result.add(t);
            } else if (hands[seat][t] >= 1 && hasPongOf(seat, t)) {
                result.add(t);
            }
        }
        return List.copyOf(result);
    }

    public void discard(int seat, int tile, long nowMs) {
        if (!"PLAYING".equals(phase)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前不是出牌阶段");
        }
        if (seat != currentSeat) {
            throw new BizException(ErrorCode.NOT_YOUR_TURN, "还没轮到你出牌");
        }
        if (tile < 0 || tile >= MahjongTile.TYPE_COUNT || hands[seat][tile] <= 0) {
            throw new BizException(ErrorCode.CARD_NOT_OWNED, "手牌中没有这张牌");
        }

        hands[seat][tile]--;
        discards.get(seat).add(tile);
        lastDrawnTile = null;
        lastDiscardSeat = seat;
        lastDiscardTile = tile;
        justKonged = false;
        lastActionAtMs = nowMs;

        pendingClaims.clear();
        submittedClaims.clear();

        for (int offset = 1; offset < SEAT_COUNT; offset++) {
            int other = (seat + offset) % SEAT_COUNT;
            Set<String> allowed = computeClaimActions(other, tile);
            if (!allowed.isEmpty()) {
                allowed.add("PASS");
                pendingClaims.put(other, allowed);
            }
        }

        if (!pendingClaims.isEmpty()) {
            phase = "CLAIMING";
            turnDeadlineMs = nowMs + CLAIM_TIMEOUT_MS;
        } else {
            advanceAndDraw((seat + 1) % SEAT_COUNT, nowMs);
        }
    }

    public void zimo(int seat, long nowMs) {
        if (!"PLAYING".equals(phase)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前不能自摸");
        }
        if (seat != currentSeat) {
            throw new BizException(ErrorCode.NOT_YOUR_TURN, "还没轮到你操作");
        }
        if (!MahjongRules.canWin(hands[seat], melds.get(seat))) {
            throw new BizException(ErrorCode.ILLEGAL_PLAY, "当前手牌尚未构成胡牌牌型");
        }
        MahjongRules.WinEvaluation eval = MahjongRules.evaluateWin(
                hands[seat], melds.get(seat), true, justKonged, baseScore, maxPayout);
        winnerSeat = seat;
        loserSeat = null;
        winType = "ZIMO";
        fanNames = eval.fanNames();
        multiplier = eval.multiplier();
        deltas = new int[SEAT_COUNT];
        for (int s = 0; s < SEAT_COUNT; s++) {
            if (s != seat) {
                deltas[s] = -eval.score();
                deltas[seat] += eval.score();
            }
        }
        phase = "SETTLED";
        lastActionAtMs = nowMs;
        endedAt = LocalDateTime.now();
    }

    public void turnKong(int seat, int tile, long nowMs) {
        if (!"PLAYING".equals(phase)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前不是出牌阶段");
        }
        if (seat != currentSeat) {
            throw new BizException(ErrorCode.NOT_YOUR_TURN, "还没轮到你操作");
        }
        if (wallRemaining() <= 0) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "牌墙已空，无法杠牌");
        }
        if (tile < 0 || tile >= MahjongTile.TYPE_COUNT) {
            throw new BizException(ErrorCode.BAD_REQUEST, "无效牌面");
        }
        if (hands[seat][tile] == 4) {
            hands[seat][tile] -= 4;
            melds.get(seat).add(new MahjongMeld("CONCEALED_KONG", tile, seat));
        } else if (hands[seat][tile] >= 1 && upgradePongToAddKong(seat, tile)) {
            hands[seat][tile] -= 1;
        } else {
            throw new BizException(ErrorCode.ILLEGAL_PLAY, "当前无法杠这张牌");
        }
        int replacement = wall[wallPos++];
        hands[seat][replacement]++;
        lastDrawnTile = replacement;
        justKonged = true;
        lastActionAtMs = nowMs;
        turnDeadlineMs = nowMs + TURN_TIMEOUT_MS;
    }

    public void submitClaim(int seat, String actionRaw, long nowMs) {
        if (!"CLAIMING".equals(phase)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前没有待响应的碰/杠/胡");
        }
        Set<String> allowed = pendingClaims.get(seat);
        if (allowed == null || submittedClaims.containsKey(seat)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "无需你响应或已提交响应");
        }
        String action = actionRaw == null ? "" : actionRaw.trim().toUpperCase();
        if (!allowed.contains(action)) {
            throw new BizException(ErrorCode.ILLEGAL_PLAY, "不允许的操作: " + action);
        }
        submittedClaims.put(seat, action);
        lastActionAtMs = nowMs;
        tryResolveClaims(nowMs);
    }

    public void resolveTimedOutClaims(long nowMs) {
        if (!"CLAIMING".equals(phase)) {
            return;
        }
        for (Integer seat : pendingClaims.keySet()) {
            submittedClaims.putIfAbsent(seat, "PASS");
        }
        tryResolveClaims(nowMs);
    }

    public int firstAutoDiscardTile(int seat) {
        if (lastDrawnTile != null && hands[seat][lastDrawnTile] > 0) {
            return lastDrawnTile;
        }
        for (int t = MahjongTile.TYPE_COUNT - 1; t >= 0; t--) {
            if (hands[seat][t] > 0) {
                return t;
            }
        }
        return -1;
    }

    private void tryResolveClaims(long nowMs) {
        // 1. 先检查顺时针/逆时针座序中是否有席位可胡牌
        Integer bestHuSeat = null;
        for (int offset = 1; offset < SEAT_COUNT; offset++) {
            int seat = (lastDiscardSeat + offset) % SEAT_COUNT;
            Set<String> allowed = pendingClaims.get(seat);
            if (allowed == null || !allowed.contains("HU")) {
                continue;
            }
            String sub = submittedClaims.get(seat);
            if (sub == null) {
                // 前序玩家尚未决定是否胡，继续等待
                return;
            }
            if ("HU".equals(sub)) {
                bestHuSeat = seat;
                break;
            }
        }

        if (bestHuSeat != null) {
            executeDiscardHu(bestHuSeat, nowMs);
            return;
        }

        // 2. 没有玩家胡牌，检查是否还有玩家未提交且有机会碰/杠
        for (Integer seat : pendingClaims.keySet()) {
            if (!submittedClaims.containsKey(seat)) {
                return;
            }
        }

        // 3. 全部已提交，查找碰或杠
        for (int offset = 1; offset < SEAT_COUNT; offset++) {
            int seat = (lastDiscardSeat + offset) % SEAT_COUNT;
            String sub = submittedClaims.get(seat);
            if ("KONG".equals(sub) && wallRemaining() > 0) {
                executeExposedKong(seat, nowMs);
                return;
            }
            if ("PONG".equals(sub)) {
                executePong(seat, nowMs);
                return;
            }
        }

        // 4. 全部 PASS，轮到下家摸牌
        pendingClaims.clear();
        submittedClaims.clear();
        advanceAndDraw((lastDiscardSeat + 1) % SEAT_COUNT, nowMs);
    }

    private void executeDiscardHu(int seat, long nowMs) {
        int tile = lastDiscardTile;
        hands[seat][tile]++;
        MahjongRules.WinEvaluation eval = MahjongRules.evaluateWin(
                hands[seat], melds.get(seat), false, false, baseScore, maxPayout);
        popLastDiscard(lastDiscardSeat);
        winnerSeat = seat;
        loserSeat = lastDiscardSeat;
        winType = "DISCARD";
        fanNames = eval.fanNames();
        multiplier = eval.multiplier();
        deltas = new int[SEAT_COUNT];
        deltas[seat] = eval.score();
        deltas[lastDiscardSeat] = -eval.score();
        pendingClaims.clear();
        submittedClaims.clear();
        phase = "SETTLED";
        lastActionAtMs = nowMs;
        endedAt = LocalDateTime.now();
    }

    private void executeExposedKong(int seat, long nowMs) {
        int tile = lastDiscardTile;
        hands[seat][tile] -= 3;
        popLastDiscard(lastDiscardSeat);
        melds.get(seat).add(new MahjongMeld("EXPOSED_KONG", tile, lastDiscardSeat));
        pendingClaims.clear();
        submittedClaims.clear();
        currentSeat = seat;
        int replacement = wall[wallPos++];
        hands[seat][replacement]++;
        lastDrawnTile = replacement;
        justKonged = true;
        phase = "PLAYING";
        lastActionAtMs = nowMs;
        turnDeadlineMs = nowMs + TURN_TIMEOUT_MS;
    }

    private void executePong(int seat, long nowMs) {
        int tile = lastDiscardTile;
        hands[seat][tile] -= 2;
        popLastDiscard(lastDiscardSeat);
        melds.get(seat).add(new MahjongMeld("PONG", tile, lastDiscardSeat));
        pendingClaims.clear();
        submittedClaims.clear();
        currentSeat = seat;
        lastDrawnTile = null;
        justKonged = false;
        phase = "PLAYING";
        lastActionAtMs = nowMs;
        turnDeadlineMs = nowMs + TURN_TIMEOUT_MS;
    }

    private void advanceAndDraw(int nextSeat, long nowMs) {
        if (wallRemaining() <= 0) {
            winnerSeat = null;
            loserSeat = null;
            winType = "DRAW";
            fanNames = List.of("流局");
            multiplier = 1;
            deltas = new int[SEAT_COUNT];
            phase = "SETTLED";
            lastActionAtMs = nowMs;
            endedAt = LocalDateTime.now();
            return;
        }
        int tile = wall[wallPos++];
        hands[nextSeat][tile]++;
        currentSeat = nextSeat;
        lastDrawnTile = tile;
        justKonged = false;
        phase = "PLAYING";
        lastActionAtMs = nowMs;
        turnDeadlineMs = nowMs + TURN_TIMEOUT_MS;
    }

    private Set<String> computeClaimActions(int seat, int tile) {
        Set<String> allowed = new LinkedHashSet<>();
        int[] probe = hands[seat].clone();
        probe[tile]++;
        if (MahjongRules.canWin(probe, melds.get(seat))) {
            allowed.add("HU");
        }
        if (hands[seat][tile] == 3 && wallRemaining() > 0) {
            allowed.add("KONG");
        }
        if (hands[seat][tile] >= 2) {
            allowed.add("PONG");
        }
        return allowed;
    }

    private boolean hasPongOf(int seat, int tile) {
        return melds.get(seat).stream().anyMatch(m -> "PONG".equals(m.type()) && m.tile() == tile);
    }

    private boolean upgradePongToAddKong(int seat, int tile) {
        List<MahjongMeld> seatMelds = melds.get(seat);
        for (int i = 0; i < seatMelds.size(); i++) {
            MahjongMeld meld = seatMelds.get(i);
            if ("PONG".equals(meld.type()) && meld.tile() == tile) {
                seatMelds.set(i, new MahjongMeld("ADD_KONG", tile, meld.fromSeat()));
                return true;
            }
        }
        return false;
    }

    private void popLastDiscard(int seat) {
        List<Integer> list = discards.get(seat);
        if (!list.isEmpty()) {
            list.remove(list.size() - 1);
        }
    }
}
