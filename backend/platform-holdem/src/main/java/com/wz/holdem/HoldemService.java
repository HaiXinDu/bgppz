package com.wz.holdem;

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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class HoldemService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    public static final String GAME_CODE = GameCodes.HOLDEM;
    private static final List<Integer> DEFAULT_ANTES = List.of(10, 20, 50, 100, 200, 500);

    private final HoldemEngine engine;
    private final HoldemRepository repository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private final long minHandIntervalMs;
    private final int maxHandsPerMinute;

    @Autowired
    public HoldemService(HoldemRepository repository,
                         GameCatalogRepository gameCatalogRepository,
                         CoinLedger coinLedger,
                         SnowflakeIdGenerator idGenerator,
                         @Value("${platform.holdem.rake-percent:5}") int rakePercent,
                         @Value("${platform.holdem.min-hand-interval-ms:3000}") long minHandIntervalMs,
                         @Value("${platform.holdem.max-hands-per-minute:20}") int maxHandsPerMinute) {
        this(new HoldemEngine(), repository, gameCatalogRepository, coinLedger, idGenerator,
                rakePercent, minHandIntervalMs, maxHandsPerMinute);
    }

    public HoldemService(HoldemEngine engine,
                         HoldemRepository repository,
                         GameCatalogRepository gameCatalogRepository,
                         CoinLedger coinLedger,
                         SnowflakeIdGenerator idGenerator,
                         int rakePercent,
                         long minHandIntervalMs,
                         int maxHandsPerMinute) {
        this.engine = engine;
        this.repository = repository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
        this.roundRules = RoundRules.builtIn(Math.clamp(rakePercent, 0, 50));
        this.minHandIntervalMs = Math.max(0, minHandIntervalMs);
        this.maxHandsPerMinute = Math.max(0, maxHandsPerMinute);
    }

    public HoldemConfigView config() {
        GameConfig cfg = gameCatalogRepository.requireConfig(GAME_CODE);
        List<Integer> antes = DEFAULT_ANTES.stream()
                .filter(c -> c >= cfg.minBet() && c <= cfg.maxBet())
                .toList();
        if (antes.isEmpty()) {
            antes = List.of(cfg.minBet());
        }
        return new HoldemConfigView(cfg.enabled(), cfg.comingSoon(),
                cfg.minBet(), cfg.maxBet(), cfg.maxPayout(), antes, summary(roundRules.current(GAME_CODE, cfg.maxPayout())));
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
    public HandView start(long userId, int anteAmount, String clientReqId) {
        GameConfig cfg = requireAvailableGame();
        if (anteAmount < cfg.minBet() || anteAmount > cfg.maxBet() || anteAmount % 10 != 0) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "盲注金额需在 " + cfg.minBet() + " ~ " + cfg.maxBet() + " 之间且为 10 的倍数");
        }

        String normalizedReqId = (clientReqId == null || clientReqId.isBlank()) ? null : clientReqId.trim();
        if (normalizedReqId != null) {
            Optional<HoldemHandRecord> existing = repository.findByUserAndReqId(userId, normalizedReqId);
            if (existing.isPresent()) {
                return toView(existing.get());
            }
        }

        if (repository.findActiveByUser(userId).isPresent()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "您有尚未结束的德州扑克牌局，请先完成当前手牌");
        }
        ensureStartAllowed(userId);
        LocalDateTime now = LocalDateTime.now();

        long handId = idGenerator.nextId();
        roundRules.start(GAME_CODE, handId, cfg.maxPayout());
        String serverSeed = ProvableRandom.newServerSeed();
        String seedCommit = ProvableRandom.commit(serverSeed);
        List<String> deck = engine.shuffleDeck(serverSeed);

        List<String> playerCards = List.of(deck.get(0), deck.get(2));
        List<String> dealerCards = List.of(deck.get(1), deck.get(3));

        int balanceAfter = coinLedger.debit(
                userId, anteAmount, GAME_CODE, "holdem:ante:" + handId, "HOLDEM_ANTE", "德州扑克盲注");

        HoldemHandRecord playing = new HoldemHandRecord(
                handId,
                userId,
                normalizedReqId,
                anteAmount,
                anteAmount,
                anteAmount * 2,
                "PREFLOP",
                "PLAYING",
                null,
                deck,
                playerCards,
                dealerCards,
                List.of(),
                null,
                null,
                "盲注已入池，请选择过牌、加注或弃牌",
                0,
                -anteAmount,
                balanceAfter,
                serverSeed,
                seedCommit,
                now,
                null);
        repository.insert(playing);
        return toView(playing);
    }

    private void ensureStartAllowed(long userId) {
        LocalDateTime now = LocalDateTime.now();
        if (minHandIntervalMs > 0) {
            long lastSettledMillis = repository.findLatestSettled(userId)
                    .map(HoldemHandRecord::settledAt)
                    .filter(Objects::nonNull)
                    .map(settledAt -> Duration.between(settledAt, now).toMillis())
                    .orElse(Long.MAX_VALUE);
            if (lastSettledMillis < minHandIntervalMs) {
                throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "开局过于频繁，请稍后再试");
            }
        }
        if (maxHandsPerMinute > 0) {
            int recentHands = repository.countCreatedSince(userId, now.minusMinutes(1));
            if (recentHands >= maxHandsPerMinute) {
                throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "每分钟开局次数已达上限，请稍后再试");
            }
        }
    }

    @Transactional
    public HandView check(long userId, long handId) {
        HoldemHandRecord hand = requirePlayingHand(userId, handId);
        String nextStreet = engine.nextStreet(hand.street());
        if ("SHOWDOWN".equals(nextStreet)) {
            return settleShowdown(hand, hand.playerInvested(), hand.potAmount(), hand.balanceAfter(),
                    "河牌过牌进入摊牌");
        }
        List<String> nextCommunity = engine.revealedCommunity(hand.deck(), nextStreet);
        String liveRank = nextCommunity.size() >= 3 ? evalRankName(hand.playerCards(), nextCommunity) : null;
        HoldemHandRecord updated = new HoldemHandRecord(
                hand.id(), hand.userId(), hand.clientReqId(), hand.anteAmount(),
                hand.playerInvested(), hand.potAmount(), nextStreet, "PLAYING", null,
                hand.deck(), hand.playerCards(), hand.dealerCards(), nextCommunity,
                liveRank, null, "双方过牌，进入 " + streetZh(nextStreet),
                0, -hand.playerInvested(), hand.balanceAfter(),
                hand.serverSeed(), hand.seedCommit(), hand.createdAt(), null);
        repository.update(updated);
        return toView(updated);
    }

    @Transactional
    public HandView bet(long userId, long handId, int multiplier) {
        if (multiplier != 1 && multiplier != 2) {
            throw new BizException(ErrorCode.BAD_REQUEST, "加注倍数仅支持 1 倍或 2 倍盲注");
        }
        HoldemHandRecord hand = requirePlayingHand(userId, handId);
        int betAmount = hand.anteAmount() * multiplier;

        int balanceAfterDebit = coinLedger.debit(
                userId, betAmount, GAME_CODE,
                "holdem:bet:" + hand.id() + ":" + hand.street(),
                "HOLDEM_BET",
                "德州加注(" + hand.street() + ")");

        int newInvested = hand.playerInvested() + betAmount;
        int potAfterPlayer = hand.potAmount() + betAmount;

        var rules = roundRules.forRound(GAME_CODE, hand.id(), maxPayoutLimit());
        int offset = rules.number("dealerCallOffsetBps");
        boolean dealerCalls = offset != 0 ? engine.shouldDealerCall(
                hand.serverSeed(), hand.street(), hand.deck(), hand.dealerCards(),
                hand.communityCards(), hand.potAmount(), betAmount, offset) : engine.shouldDealerCall(
                hand.serverSeed(), hand.street(), hand.deck(), hand.dealerCards(),
                hand.communityCards(), hand.potAmount(), betAmount);

        if (!dealerCalls) {
            int maxPayout = rules.maxPayout();
            int rake = hand.potAmount() - applyRake(hand.potAmount(), rules);
            int potAfterRake = potAfterPlayer - rake;
            int payout = capPayout(potAfterRake, maxPayout);
            int finalBalance = balanceAfterDebit;
            if (payout > 0) {
                finalBalance = coinLedger.credit(
                        userId, payout, GAME_CODE, "holdem:win:" + hand.id(), "HOLDEM_WIN",
                        "德州赢得底池(庄家弃牌)");
            }
            LocalDateTime now = LocalDateTime.now();
            HoldemHandRecord settled = new HoldemHandRecord(
                    hand.id(), hand.userId(), hand.clientReqId(), hand.anteAmount(),
                    newInvested, potAfterPlayer, hand.street(), "SETTLED", "DEALER_FOLD",
                    hand.deck(), hand.playerCards(), hand.dealerCards(), hand.communityCards(),
                    hand.playerHandRank(), null,
                    "您在 " + streetZh(hand.street()) + " 加注 " + betAmount + "，庄家弃牌认负！"
                            + (rake > 0 ? "（抽水 " + rake + "）" : ""),
                    payout, payout - newInvested, finalBalance,
                    hand.serverSeed(), hand.seedCommit(), hand.createdAt(), now);
            repository.update(settled);
            return toView(settled);
        }

        int newPot = potAfterPlayer + betAmount;
        String nextStreet = engine.nextStreet(hand.street());
        if ("SHOWDOWN".equals(nextStreet)) {
            return settleShowdown(hand, newInvested, newPot, balanceAfterDebit,
                    "河牌加注 " + betAmount + "，庄家跟注并进入摊牌");
        }

        List<String> nextCommunity = engine.revealedCommunity(hand.deck(), nextStreet);
        String liveRank = nextCommunity.size() >= 3 ? evalRankName(hand.playerCards(), nextCommunity) : null;
        HoldemHandRecord updated = new HoldemHandRecord(
                hand.id(), hand.userId(), hand.clientReqId(), hand.anteAmount(),
                newInvested, newPot, nextStreet, "PLAYING", null,
                hand.deck(), hand.playerCards(), hand.dealerCards(), nextCommunity,
                liveRank, null,
                "加注 " + betAmount + "，庄家跟注进入 " + streetZh(nextStreet),
                0, -newInvested, balanceAfterDebit,
                hand.serverSeed(), hand.seedCommit(), hand.createdAt(), null);
        repository.update(updated);
        return toView(updated);
    }

    @Transactional
    public HandView fold(long userId, long handId) {
        HoldemHandRecord hand = requirePlayingHand(userId, handId);
        LocalDateTime now = LocalDateTime.now();
        HoldemHandRecord settled = new HoldemHandRecord(
                hand.id(), hand.userId(), hand.clientReqId(), hand.anteAmount(),
                hand.playerInvested(), hand.potAmount(), hand.street(), "SETTLED", "FOLD",
                hand.deck(), hand.playerCards(), hand.dealerCards(), hand.communityCards(),
                hand.playerHandRank(), null, "您在 " + streetZh(hand.street()) + " 选择弃牌",
                0, -hand.playerInvested(), hand.balanceAfter(),
                hand.serverSeed(), hand.seedCommit(), hand.createdAt(), now);
        repository.update(settled);
        return toView(settled);
    }

    private HandView settleShowdown(HoldemHandRecord hand,
                                    int newInvested,
                                    int newPot,
                                    int currentBalance,
                                    String notePrefix) {
        List<String> allCommunity = engine.revealedCommunity(hand.deck(), "SHOWDOWN");
        HoldemEvaluator evaluator = engine.evaluator();

        List<String> playerPool = combine(hand.playerCards(), allCommunity);
        List<String> dealerPool = combine(hand.dealerCards(), allCommunity);

        HoldemEvaluator.EvaluatedHand playerBest = evaluator.evaluateBest(playerPool);
        HoldemEvaluator.EvaluatedHand dealerBest = evaluator.evaluateBest(dealerPool);

        int cmp = playerBest.compareTo(dealerBest);
        String outcome = cmp > 0 ? "WIN" : (cmp < 0 ? "LOSE" : "SPLIT");
        var rules = roundRules.forRound(GAME_CODE, hand.id(), maxPayoutLimit());
        int potAfterRake = applyRake(newPot, rules);
        int rawPayout = switch (outcome) {
            case "WIN" -> potAfterRake;
            case "SPLIT" -> potAfterRake / 2;
            default -> 0;
        };
        int payout = capPayout(rawPayout, rules.maxPayout());
        int finalBalance = currentBalance;
        if (payout > 0) {
            finalBalance = coinLedger.credit(
                    hand.userId(), payout, GAME_CODE, "holdem:win:" + hand.id(), "HOLDEM_WIN",
                    "德州摊牌(" + outcome + ")");
        }

        LocalDateTime now = LocalDateTime.now();
        HoldemHandRecord settled = new HoldemHandRecord(
                hand.id(), hand.userId(), hand.clientReqId(), hand.anteAmount(),
                newInvested, newPot, "SHOWDOWN", "SETTLED", outcome,
                hand.deck(), hand.playerCards(), hand.dealerCards(), allCommunity,
                playerBest.category().name(), dealerBest.category().name(),
                notePrefix + " · 我方[" + playerBest.category().label() + "] vs 庄家["
                        + dealerBest.category().label() + "]" + rakeNote(newPot, potAfterRake),
                payout, payout - newInvested, finalBalance,
                hand.serverSeed(), hand.seedCommit(), hand.createdAt(), now);
        repository.update(settled);
        return toView(settled);
    }

    private String evalRankName(List<String> hole, List<String> community) {
        return engine.evaluator().evaluateBest(combine(hole, community)).category().name();
    }

    private List<String> combine(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a.size() + b.size());
        out.addAll(a);
        out.addAll(b);
        return out;
    }

    private HoldemHandRecord requirePlayingHand(long userId, long handId) {
        HoldemHandRecord hand = repository.findById(handId)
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
                .orElseThrow(() -> new BizException(ErrorCode.GAME_DISABLED, "德州扑克暂未开放"));
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "德州扑克维护中");
        }
        return cfg;
    }

    private int maxPayoutLimit() {
        return gameCatalogRepository.findByCode(GAME_CODE)
                .map(GameConfig::maxPayout)
                .orElse(100_000);
    }

    private int capPayout(int payout, int maxPayout) {
        return maxPayout > 0 ? Math.min(payout, maxPayout) : payout;
    }

    static int applyRake(int pot, RoundRules.Snapshot rules) {
        return pot - (int) ((long) pot * rules.number("rakeBps") / 10_000L);
    }

    private String rakeNote(int pot, int potAfterRake) {
        int rake = pot - potAfterRake;
        return rake > 0 ? "（抽水 " + rake + "）" : "";
    }

    private String streetZh(String street) {
        return switch (street) {
            case "PREFLOP" -> "翻牌前";
            case "FLOP" -> "翻牌圈";
            case "TURN" -> "转牌圈";
            case "RIVER" -> "河牌圈";
            case "SHOWDOWN" -> "摊牌";
            default -> street;
        };
    }

    private HandView toView(HoldemHandRecord record) {
        boolean playing = "PLAYING".equals(record.status());
        List<String> visibleDealerCards = playing ? List.of("BACK", "BACK") : record.dealerCards();

        List<String> playerBestFive = List.of();
        if (record.communityCards().size() >= 3) {
            playerBestFive = engine.evaluator()
                    .evaluateBest(combine(record.playerCards(), record.communityCards()))
                    .bestFive();
        }

        List<String> dealerBestFive = List.of();
        if (!playing && "SHOWDOWN".equals(record.street()) && record.communityCards().size() >= 5) {
            dealerBestFive = engine.evaluator()
                    .evaluateBest(combine(record.dealerCards(), record.communityCards()))
                    .bestFive();
        }

        boolean canCheck = playing;
        boolean canFold = playing;
        boolean canBet1x = playing && record.balanceAfter() >= record.anteAmount();
        boolean canBet2x = playing && record.balanceAfter() >= record.anteAmount() * 2;

        return new HandView(
                String.valueOf(record.id()),
                playing ? summary(roundRules.forRound(GAME_CODE, record.id(), 100_000)) : null,
                record.status(),
                record.street(),
                record.outcome(),
                record.anteAmount(),
                record.playerInvested(),
                record.potAmount(),
                record.playerCards(),
                visibleDealerCards,
                record.communityCards(),
                record.playerHandRank(),
                HoldemEvaluator.HandCategory.labelOf(record.playerHandRank()),
                playing ? null : record.dealerHandRank(),
                playing ? null : HoldemEvaluator.HandCategory.labelOf(record.dealerHandRank()),
                playerBestFive,
                dealerBestFive,
                record.lastActionNote(),
                record.payoutAmount(),
                record.netAmount(),
                record.balanceAfter(),
                canCheck,
                canBet1x,
                canBet2x,
                canFold,
                record.seedCommit(),
                playing ? null : record.serverSeed(),
                record.createdAt(),
                record.settledAt());
    }

    public record HoldemConfigView(
            boolean enabled,
            boolean comingSoon,
            int minBet,
            int maxBet,
            int maxPayout,
            List<Integer> anteOptions,
            String ruleSummary
    ) {
    }

    private String summary(RoundRules.Snapshot rules) {
        return "单挑德州 · 底池抽水 " + rules.number("rakeBps") / 100.0
                + "% · 赔付上限 " + rules.maxPayout() + " · 规则 v" + rules.version();
    }

    public record HandView(
            String handId,
            String ruleSummary,
            String status,
            String street,
            String outcome,
            int anteAmount,
            int playerInvested,
            int potAmount,
            List<String> playerCards,
            List<String> dealerCards,
            List<String> communityCards,
            String playerHandRank,
            String playerHandLabel,
            String dealerHandRank,
            String dealerHandLabel,
            List<String> playerBestFive,
            List<String> dealerBestFive,
            String lastActionNote,
            int payoutAmount,
            int netAmount,
            int balanceAfter,
            boolean canCheck,
            boolean canBet1x,
            boolean canBet2x,
            boolean canFold,
            String seedCommit,
            String serverSeed,
            LocalDateTime createdAt,
            LocalDateTime settledAt
    ) {
    }
}
