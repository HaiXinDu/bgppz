package com.wz.blackjack;

import com.wz.score.game.rules.RoundRules;
import com.wz.common.api.ErrorCode;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class BlackjackService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    public static final String GAME_CODE = GameCodes.BLACKJACK;
    private static final List<Integer> DEFAULT_CHIPS = List.of(10, 20, 50, 100, 200, 500);

    private final BlackjackEngine engine;
    private final BlackjackRepository repository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;

    @Autowired
    public BlackjackService(BlackjackRepository repository,
                            GameCatalogRepository gameCatalogRepository,
                            CoinLedger coinLedger,
                            SnowflakeIdGenerator idGenerator) {
        this(new BlackjackEngine(), repository, gameCatalogRepository, coinLedger, idGenerator);
    }

    public BlackjackService(BlackjackEngine engine,
                            BlackjackRepository repository,
                            GameCatalogRepository gameCatalogRepository,
                            CoinLedger coinLedger,
                            SnowflakeIdGenerator idGenerator) {
        this.engine = engine;
        this.repository = repository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
    }

    public BlackjackConfigView config() {
        GameConfig cfg = gameCatalogRepository.requireConfig(GAME_CODE);
        List<Integer> chips = DEFAULT_CHIPS.stream()
                .filter(c -> c >= cfg.minBet() && c <= cfg.maxBet())
                .toList();
        if (chips.isEmpty()) {
            chips = List.of(cfg.minBet());
        }
        return new BlackjackConfigView(cfg.enabled(), cfg.comingSoon(),
                cfg.minBet(), cfg.maxBet(), cfg.maxPayout(), chips, summary(roundRules.current(GAME_CODE, cfg.maxPayout())));
    }

    public Optional<HandView> activeHand(long userId) {
        return repository.findActiveByUser(userId).map(this::toView);
    }

    public List<HandView> history(long userId, int limit) {
        return repository.recentByUser(userId, limit).stream()
                .map(this::toView)
                .toList();
    }

    @Transactional
    public HandView start(long userId, int betAmount, String clientReqId) {
        GameConfig cfg = requireAvailableGame();
        if (betAmount < cfg.minBet() || betAmount > cfg.maxBet() || betAmount % 10 != 0) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "下注金额需在 " + cfg.minBet() + " ~ " + cfg.maxBet() + " 之间且为 10 的倍数");
        }

        String normalizedReqId = (clientReqId == null || clientReqId.isBlank()) ? null : clientReqId.trim();
        if (normalizedReqId != null) {
            Optional<BlackjackHandRecord> existing = repository.findByUserAndReqId(userId, normalizedReqId);
            if (existing.isPresent()) {
                return toView(existing.get());
            }
        }

        if (repository.findActiveByUser(userId).isPresent()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "您有尚未结束的 21 点牌局，请先完成当前手牌");
        }

        long handId = idGenerator.nextId();
        var rules = roundRules.start(GAME_CODE, handId, cfg.maxPayout());
        String serverSeed = ProvableRandom.newServerSeed();
        String seedCommit = ProvableRandom.commit(serverSeed);
        List<String> deck = engine.shuffleDeck(serverSeed);

        // 发牌顺序：闲1、庄1（明牌）、闲2、庄2（暗牌）
        List<String> playerCards = List.of(deck.get(0), deck.get(2));
        List<String> dealerCards = List.of(deck.get(1), deck.get(3));

        int balanceAfter = coinLedger.debit(
                userId, betAmount, GAME_CODE, "bj:bet:" + handId, "BLACKJACK_BET", "21点开局下注");

        LocalDateTime now = LocalDateTime.now();
        BlackjackEngine.OutcomeResult natural = engine.resolveNatural(betAmount, playerCards, dealerCards, rules);
        if (natural != null) {
            int payout = capPayout(natural.payoutAmount(), cfg.maxPayout());
            if (payout > 0) {
                balanceAfter = coinLedger.credit(
                        userId, payout, GAME_CODE, "bj:win:" + handId, "BLACKJACK_WIN",
                        "21点起手结算(" + natural.outcome() + ")");
            }
            BlackjackHandRecord settled = new BlackjackHandRecord(
                    handId, userId, normalizedReqId, betAmount, false,
                    deck, playerCards, dealerCards,
                    "SETTLED", natural.outcome(), payout, payout - betAmount, balanceAfter,
                    serverSeed, seedCommit, now, now);
            repository.insert(settled);
            return toView(settled);
        }

        BlackjackHandRecord playing = new BlackjackHandRecord(
                handId, userId, normalizedReqId, betAmount, false,
                deck, playerCards, dealerCards,
                "PLAYING", null, 0, -betAmount, balanceAfter,
                serverSeed, seedCommit, now, null);
        repository.insert(playing);
        return toView(playing);
    }

    private static final Object[] HAND_LOCKS = new Object[64];
    static {
        for (int i = 0; i < HAND_LOCKS.length; i++) {
            HAND_LOCKS[i] = new Object();
        }
    }

    private static Object handLock(long handId) {
        return HAND_LOCKS[(int) (handId & (HAND_LOCKS.length - 1))];
    }

    @Transactional
    public HandView hit(long userId, long handId) {
        synchronized (handLock(handId)) {
            BlackjackHandRecord hand = requirePlayingHand(userId, handId);
            int nextIdx = hand.playerCards().size() + hand.dealerCards().size();
            if (nextIdx >= hand.deck().size()) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "牌靴已耗尽");
            }
            List<String> nextPlayer = new ArrayList<>(hand.playerCards());
            nextPlayer.add(hand.deck().get(nextIdx));

            BlackjackEngine.HandEval eval = engine.evaluate(nextPlayer);
            if (eval.bust()) {
                return saveSettledBust(hand, hand.betAmount(), hand.doubled(), nextPlayer, hand.balanceAfter());
            }
            if (eval.total() == 21) {
                return finishDealerAndSettle(hand, hand.betAmount(), hand.doubled(), nextPlayer, hand.balanceAfter());
            }

            BlackjackHandRecord updated = new BlackjackHandRecord(
                    hand.id(), hand.userId(), hand.clientReqId(), hand.betAmount(), hand.doubled(),
                    hand.deck(), List.copyOf(nextPlayer), hand.dealerCards(),
                    "PLAYING", null, 0, -hand.betAmount(), hand.balanceAfter(),
                    hand.serverSeed(), hand.seedCommit(), hand.createdAt(), null);
            repository.update(updated);
            return toView(updated);
        }
    }

    @Transactional
    public HandView stand(long userId, long handId) {
        synchronized (handLock(handId)) {
            BlackjackHandRecord hand = requirePlayingHand(userId, handId);
            return finishDealerAndSettle(hand, hand.betAmount(), hand.doubled(), hand.playerCards(), hand.balanceAfter());
        }
    }

    @Transactional
    public HandView doubleDown(long userId, long handId) {
        synchronized (handLock(handId)) {
            BlackjackHandRecord hand = requirePlayingHand(userId, handId);
            if (hand.doubled() || hand.playerCards().size() != 2) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "仅首轮两张牌且未加倍时可执行双倍下注");
            }
            int extraBet = hand.betAmount();
            int balanceAfterDebit = coinLedger.debit(
                    userId, extraBet, GAME_CODE, "bj:dbl:" + hand.id(), "BLACKJACK_DOUBLE", "21点双倍下注");
            int totalBet = extraBet * 2;

            int nextIdx = hand.playerCards().size() + hand.dealerCards().size();
            List<String> nextPlayer = new ArrayList<>(hand.playerCards());
            nextPlayer.add(hand.deck().get(nextIdx));

            BlackjackEngine.HandEval eval = engine.evaluate(nextPlayer);
            if (eval.bust()) {
                return saveSettledBust(hand, totalBet, true, nextPlayer, balanceAfterDebit);
            }
            return finishDealerAndSettle(hand, totalBet, true, nextPlayer, balanceAfterDebit);
        }
    }

    private HandView saveSettledBust(BlackjackHandRecord hand,
                                     int totalBet,
                                     boolean doubled,
                                     List<String> playerCards,
                                     int balanceAfter) {
        LocalDateTime now = LocalDateTime.now();
        BlackjackHandRecord settled = new BlackjackHandRecord(
                hand.id(), hand.userId(), hand.clientReqId(), totalBet, doubled,
                hand.deck(), List.copyOf(playerCards), hand.dealerCards(),
                "SETTLED", "BUST", 0, -totalBet, balanceAfter,
                hand.serverSeed(), hand.seedCommit(), hand.createdAt(), now);
        repository.update(settled);
        return toView(settled);
    }

    private HandView finishDealerAndSettle(BlackjackHandRecord hand,
                                           int totalBet,
                                           boolean doubled,
                                           List<String> playerCards,
                                           int currentBalance) {
        List<String> dealerCards = new ArrayList<>(hand.dealerCards());
        int cursor = playerCards.size() + dealerCards.size();
        var rules = roundRules.forRound(GAME_CODE, hand.id(), gameCatalogRepository.findByCode(GAME_CODE)
                .map(GameConfig::maxPayout).orElse(100_000));
        while (engine.shouldDealerHit(dealerCards, rules) && cursor < hand.deck().size()) {
            dealerCards.add(hand.deck().get(cursor++));
        }

        BlackjackEngine.OutcomeResult result = engine.resolveFinal(totalBet, playerCards, dealerCards, rules);
        int maxPayout = rules.maxPayout();
        int payout = capPayout(result.payoutAmount(), maxPayout);
        int finalBalance = currentBalance;
        if (payout > 0) {
            finalBalance = coinLedger.credit(
                    hand.userId(), payout, GAME_CODE, "bj:win:" + hand.id(), "BLACKJACK_WIN",
                    "21点结算(" + result.outcome() + ")");
        }

        LocalDateTime now = LocalDateTime.now();
        BlackjackHandRecord settled = new BlackjackHandRecord(
                hand.id(), hand.userId(), hand.clientReqId(), totalBet, doubled,
                hand.deck(), List.copyOf(playerCards), List.copyOf(dealerCards),
                "SETTLED", result.outcome(), payout, payout - totalBet, finalBalance,
                hand.serverSeed(), hand.seedCommit(), hand.createdAt(), now);
        repository.update(settled);
        return toView(settled);
    }

    private BlackjackHandRecord requirePlayingHand(long userId, long handId) {
        BlackjackHandRecord hand = repository.findById(handId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "牌局不存在"));
        if (hand.userId() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权操作他人牌局");
        }
        if (!"PLAYING".equals(hand.status())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "该牌局已结算");
        }
        return hand;
    }

    private GameConfig requireAvailableGame() {
        GameConfig cfg = gameCatalogRepository.findByCode(GAME_CODE)
                .orElseThrow(() -> new BizException(ErrorCode.GAME_DISABLED, "21 点暂未开放"));
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "21 点维护中");
        }
        return cfg;
    }

    private int capPayout(int payout, int maxPayout) {
        return maxPayout > 0 ? Math.min(payout, maxPayout) : payout;
    }

    private HandView toView(BlackjackHandRecord record) {
        boolean playing = "PLAYING".equals(record.status());
        BlackjackEngine.HandEval playerEval = engine.evaluate(record.playerCards());

        List<String> visibleDealerCards;
        int visibleDealerTotal;
        if (playing) {
            String upCard = record.dealerCards().isEmpty() ? "BACK" : record.dealerCards().get(0);
            visibleDealerCards = record.dealerCards().size() > 1 ? List.of(upCard, "BACK") : List.of(upCard);
            visibleDealerTotal = engine.evaluate(List.of(upCard)).total();
        } else {
            visibleDealerCards = record.dealerCards();
            visibleDealerTotal = engine.evaluate(record.dealerCards()).total();
        }

        boolean canHit = playing && !playerEval.bust() && playerEval.total() < 21;
        boolean canStand = playing;
        boolean canDouble = playing && !record.doubled()
                && record.playerCards().size() == 2
                && record.balanceAfter() >= record.betAmount();

        return new HandView(
                String.valueOf(record.id()),
                playing ? summary(roundRules.forRound(GAME_CODE, record.id(), 100_000)) : null,
                record.status(),
                record.betAmount(),
                record.doubled(),
                record.playerCards(),
                playerEval.total(),
                playerEval.soft(),
                visibleDealerCards,
                visibleDealerTotal,
                record.outcome(),
                record.payoutAmount(),
                record.netAmount(),
                record.balanceAfter(),
                canHit,
                canStand,
                canDouble,
                record.seedCommit(),
                playing ? null : record.serverSeed(),
                record.createdAt(),
                record.settledAt());
    }

    public record BlackjackConfigView(
            boolean enabled,
            boolean comingSoon,
            int minBet,
            int maxBet,
            int maxPayout,
            List<Integer> chipOptions,
            String ruleSummary
    ) {
    }

    private String summary(RoundRules.Snapshot rules) {
        boolean hit = "HIT".equals(rules.values().required("dealerSoft17").asText());
        return "软 17 " + (hit ? "补牌" : "停牌") + " · 天胡净赢 "
                + rules.number("blackjackProfitNumerator") + ":" + rules.number("blackjackProfitDenominator")
                + " · 普通胜出含本金 ×" + rules.number("winReturn")
                + " · 赔付上限 " + rules.maxPayout() + " · 规则 v" + rules.version();
    }

    public record HandView(
            String handId,
            String ruleSummary,
            String status,
            int betAmount,
            boolean doubled,
            List<String> playerCards,
            int playerTotal,
            boolean playerSoft,
            List<String> dealerCards,
            int dealerTotal,
            String outcome,
            int payoutAmount,
            int netAmount,
            int balanceAfter,
            boolean canHit,
            boolean canStand,
            boolean canDouble,
            String seedCommit,
            String serverSeed,
            LocalDateTime createdAt,
            LocalDateTime settledAt
    ) {
    }
}
