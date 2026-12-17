package com.wz.mahjong;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.rules.RoundRules;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 麻将局内动作处理、机器人步进、结算落库与视图构建协作者。
 */
final class MahjongActionProcessor {

    private static final long BOT_DELAY_MS = 700L;

    private final MahjongRepository repository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private final MahjongSnapshotCoordinator snapshotCoordinator;
    private final Supplier<RoundRules> roundRulesSupplier;
    private final ObjectMapper objectMapper = new ObjectMapper();

    MahjongActionProcessor(MahjongRepository repository,
                           CoinLedger coinLedger,
                           SnowflakeIdGenerator idGenerator,
                           MahjongSnapshotCoordinator snapshotCoordinator,
                           Supplier<RoundRules> roundRulesSupplier) {
        this.repository = repository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
        this.snapshotCoordinator = snapshotCoordinator;
        this.roundRulesSupplier = roundRulesSupplier;
    }

    void startNewRound(MahjongTable table, int maxPayout) {
        long matchId = idGenerator.nextId();
        var rules = roundRulesSupplier.get().start(MahjongService.GAME_CODE, matchId, maxPayout);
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

    boolean driveSingleStep(MahjongTable table, MahjongGameState game, long nowMs) {
        if ("SETTLED".equals(game.phase())) {
            return true;
        }
        if ("CLAIMING".equals(game.phase())) {
            boolean acted = false;
            for (Integer seatNo : List.copyOf(game.pendingSeats())) {
                MahjongSeat seat = table.seat(seatNo);
                if (seat.robot() && nowMs - game.lastActionAtMs() >= botDelayFor(seat, game.lastActionAtMs(), seatNo)) {
                    String level = effectiveBotLevel(table, game);
                    String action = MahjongBot.decideClaim(
                            game, seatNo, game.pendingActionsOf(seatNo), level, seat.botStyle());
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
                String level = effectiveBotLevel(table, game);
                MahjongBot.TurnDecision decision = MahjongBot.decideTurn(game, seatNo, level, seat.botStyle());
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

    void afterAction(MahjongTable table, Map<Long, MahjongTable> tables, Runnable broadcast) {
        MahjongGameState game = table.game();
        if (game != null && "SETTLED".equals(game.phase()) && !table.settledPersisted()) {
            snapshotCoordinator.settleAtomicallyAndBroadcast(
                    table, tables, () -> settleTableMatch(table, game), broadcast);
            return;
        }
        snapshotCoordinator.saveBeforeBroadcast(table, broadcast);
    }

    MahjongService.MahjongTableView viewFor(MahjongTable table, long viewerUserId) {
        MahjongSeat mySeatObj = table.findSeatByUserId(viewerUserId).orElse(null);
        int mySeat = mySeatObj == null ? -1 : mySeatObj.no();
        MahjongGameState game = table.game();
        boolean settled = game != null && "SETTLED".equals(game.phase());

        List<MahjongService.SeatView> seatViews = new ArrayList<>(MahjongGameState.SEAT_COUNT);
        int[] deltas = game == null ? new int[MahjongGameState.SEAT_COUNT] : game.deltas();
        for (int s = 0; s < MahjongGameState.SEAT_COUNT; s++) {
            MahjongSeat seat = table.seat(s);
            List<String> handCodes = List.of();
            int handSize = 0;
            List<MahjongService.MeldView> melds = List.of();
            List<String> discards = List.of();
            if (game != null) {
                handSize = game.handSize(s);
                if (s == mySeat || settled) {
                    handCodes = game.handList(s).stream().map(MahjongTile::toCode).toList();
                }
                melds = game.meldsOf(s).stream()
                        .map(m -> new MahjongService.MeldView(m.type(), MahjongTile.toCode(m.tile()), m.fromSeat()))
                        .toList();
                discards = game.discardsOf(s).stream().map(MahjongTile::toCode).toList();
            }
            seatViews.add(new MahjongService.SeatView(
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
        return new MahjongService.MahjongTableView(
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

    private static String effectiveBotLevel(MahjongTable table, MahjongGameState game) {
        if (game.easyBots()) {
            return "EASY";
        }
        return table.botLevel();
    }

    private long botDelayFor(MahjongSeat seat, long lastActionAtMs, int seatNo) {
        if (!seat.disguised()) {
            return BOT_DELAY_MS;
        }
        return 950L + Math.floorMod(lastActionAtMs * 31L + seatNo * 97L, 1250L);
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
                        coinLedger.debit(loser.userId(), charge, MahjongService.GAME_CODE,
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
                coinLedger.credit(winner.userId(), cappedWin, MahjongService.GAME_CODE,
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
}
