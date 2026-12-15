package com.wz.admin.rules;

import com.wz.baccarat.BaccaratBetType;
import com.wz.baccarat.BaccaratEngine;
import com.wz.blackjack.BlackjackEngine;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.lottery.LotteryEngine;
import com.wz.roulette.RouletteBetType;
import com.wz.roulette.RouletteEngine;
import com.wz.score.game.GameConfig;
import com.wz.score.game.rules.RoundRules.Snapshot;
import com.wz.slot.SlotEngine;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Stateless game engines only. No catalog writes, live seeds, wallet or game services. */
final class RuleSampler {
    static final int REFERENCE_SAMPLES = 10_000;
    private static final RouletteEngine WHEEL = new RouletteEngine();
    private static final LotteryEngine LOTTERY = new LotteryEngine();
    private static final BaccaratEngine BACCARAT = new BaccaratEngine();
    private static final BlackjackEngine BLACKJACK = new BlackjackEngine();
    private static final RouletteBetType[] AREAS = RouletteBetType.values();
    private static final BaccaratBetType[] SIDES = BaccaratBetType.values();
    private static final List<Integer> TICKET = List.of(1, 2, 3, 4, 5, 6);
    private static final String BASELINE_SEED = "rules-baseline-v1";

    private final String code;
    private final Snapshot rules;
    private final int stake;
    private final SlotEngine slot;

    RuleSampler(String code, Snapshot rules, int stake) {
        this.code = code;
        this.rules = rules;
        this.stake = stake;
        this.slot = "slot".equals(code) ? new SlotEngine(rules) : null;
    }

    static int bet(GameConfig cfg, Integer requested) {
        int step = switch (cfg.gameCode()) {
            case "slot" -> SlotEngine.LINE_COUNT;
            case "lottery" -> LotteryEngine.UNIT_PRICE;
            case "blackjack", "baccarat" -> 10;
            default -> 1;
        };
        int amount = requested == null ? Math.ceilDiv(cfg.minBet(), step) * step : requested;
        if (amount < cfg.minBet() || amount > cfg.maxBet() || amount % step != 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "模拟投入不符合游戏限额或步长");
        }
        return amount;
    }

    record Sample(int stake, int payout) {}

    Sample play(String seed, int i) {
        int cap = rules.maxPayout();
        return switch (code) {
            case "slot" -> new Sample(stake, slot.spinWithSeed(seed, stake, cap).payoutAmount());
            case "roulette" -> new Sample(stake, roulette(AREAS[i % AREAS.length], WHEEL.drawNumber(seed, "preview")));
            case "lottery" -> {
                var draw = LOTTERY.drawWithSeed(seed, "preview");
                yield new Sample(stake, ticket(draw.redBalls(), draw.blueBall()));
            }
            case "baccarat" -> new Sample(stake, baccarat(SIDES[i % SIDES.length], BACCARAT.deal(seed)));
            case "blackjack" -> blackjack(BLACKJACK.shuffleDeck(seed)).sample();
            default -> throw new IllegalArgumentException(code);
        };
    }

    private int roulette(RouletteBetType type, int number) {
        return WHEEL.computePayout(type, type == RouletteBetType.STRAIGHT ? 17 : null,
                number, stake, rules.maxPayout(), rules.multiplier("returnMultipliers", type));
    }

    private int ticket(List<Integer> reds, int blue) {
        return LOTTERY.evaluate(TICKET, 1, reds, blue, stake, rules).payoutAmount();
    }

    private int capped(int payout) {
        return rules.maxPayout() > 0 ? Math.min(payout, rules.maxPayout()) : payout;
    }

    private int baccarat(BaccaratBetType side, BaccaratEngine.DealResult deal) {
        return capped(BACCARAT.settleBet(side, stake, deal, rules).payoutAmount());
    }

    // Baseline v1 uses only the player's hand. Double on an initial 11, otherwise stand at 17.
    private record Hand(String outcome, Sample sample) {}

    private Hand blackjack(List<String> deck) {
        var player = new ArrayList<>(List.of(deck.get(0), deck.get(2)));
        var dealer = new ArrayList<>(List.of(deck.get(1), deck.get(3)));
        var natural = BLACKJACK.resolveNatural(stake, player, dealer, rules);
        if (natural != null) return new Hand(natural.outcome(), new Sample(stake, capped(natural.payoutAmount())));
        int cursor = 4;
        boolean doubled = BLACKJACK.evaluate(player).total() == 11;
        int invested = doubled ? stake * 2 : stake;
        if (doubled) {
            player.add(deck.get(cursor++));
        } else {
            while (BLACKJACK.evaluate(player).total() < 17) player.add(deck.get(cursor++));
        }
        if (!BLACKJACK.evaluate(player).bust()) {
            while (BLACKJACK.shouldDealerHit(dealer, rules)) dealer.add(deck.get(cursor++));
        }
        var result = BLACKJACK.resolveFinal(invested, player, dealer, rules);
        return new Hand(result.outcome(), new Sample(invested, capped(result.payoutAmount())));
    }

    /** Rates are percentages, matching the admin finance API. */
    double reference() {
        return switch (code) {
            case "slot" -> slot.theoreticalRtp(); // Before cap, five equal lines.
            case "roulette" -> {
                long sum = 0;
                for (var area : AREAS) {
                    for (int n = 0; n < RouletteEngine.POCKET_COUNT; n++) sum += roulette(area, n);
                }
                yield 100.0 * sum / ((long) stake * AREAS.length * RouletteEngine.POCKET_COUNT);
            }
            case "lottery" -> lotteryReference();
            case "blackjack", "baccarat" -> cardReference();
            default -> throw new IllegalArgumentException(code);
        };
    }

    private double lotteryReference() {
        // Supply one representative draw for each hit count to the production tier resolver.
        double weighted = 0;
        for (int k = 0; k <= 6; k++) {
            var reds = new ArrayList<>(TICKET.subList(0, k));
            for (int n = 7; reds.size() < 6; n++) reds.add(n);
            long ways = choose(6, k) * choose(27, 6 - k);
            weighted += ways * (ticket(reds, 1) + 15.0 * ticket(reds, 2));
        }
        return 100 * weighted / (choose(33, 6) * 16.0 * stake);
    }

    private static long choose(int n, int k) {
        long value = 1;
        for (int i = 1; i <= k; i++) value = value * (n - i + 1) / i;
        return value;
    }

    // Only soft-17 changes the path of a hand. Keep a representative deal and frequency
    // per outcome, then reprice it with each version's real engine (including rounding).
    private record Deal(List<String> cards, BaccaratBetType side, int count) {}
    private static final ConcurrentHashMap<String, List<Deal>> BASELINES = new ConcurrentHashMap<>();

    private double cardReference() {
        boolean bj = "blackjack".equals(code);
        String key = bj ? code + rules.values().required("dealerSoft17").asText() : code;
        var draws = BASELINES.computeIfAbsent(key, ignored -> baseline(bj));
        long paid = 0, invested = 0;
        for (var draw : draws) {
            var result = bj ? blackjack(draw.cards()).sample()
                    : new Sample(stake, baccarat(draw.side(), BACCARAT.dealFromCards(draw.cards())));
            paid += (long) draw.count() * result.payout();
            invested += (long) draw.count() * result.stake();
        }
        return 100.0 * paid / invested;
    }

    private List<Deal> baseline(boolean bj) {
        var bins = new LinkedHashMap<String, Deal>();
        var seeds = new Seeds(BASELINE_SEED);
        for (int i = 0; i < REFERENCE_SAMPLES; i++) {
            String seed = seeds.next(i);
            var cards = bj ? BLACKJACK.shuffleDeck(seed) : BACCARAT.drawSixCards(seed);
            var side = bj ? null : SIDES[i % SIDES.length];
            String outcome;
            if (bj) {
                var hand = blackjack(cards);
                outcome = hand.outcome() + ":" + (hand.sample().stake() > stake);
            } else {
                var deal = BACCARAT.dealFromCards(cards);
                outcome = side + ":" + deal.winner() + ":" + deal.bankerSix()
                        + ":" + deal.playerPair() + ":" + deal.bankerPair();
            }
            bins.merge(outcome, new Deal(cards, side, 1),
                    (old, next) -> new Deal(old.cards(), old.side(), old.count() + 1));
        }
        return List.copyOf(bins.values());
    }

    static final class Seeds {
        private final MessageDigest digest;
        private final byte[] prefix;

        Seeds(String seed) {
            prefix = (seed + ":").getBytes(StandardCharsets.UTF_8);
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        String next(int i) {
            digest.update(prefix);
            return HexFormat.of().formatHex(digest.digest(Integer.toString(i).getBytes(StandardCharsets.US_ASCII)));
        }
    }
}
