package com.wz.blackjack;

import com.wz.common.crypto.ProvableRandom;

import java.util.ArrayList;
import com.wz.score.game.rules.RoundRules;
import java.util.List;

/**
 * 经典 21 点核心规则引擎：
 * <ul>
 *     <li>单副 52 张标准扑克牌（不含大小王），使用服务器种子确定性洗牌</li>
 *     <li>A 可作 11 或 1 点；J/Q/K 作 10 点</li>
 *     <li>庄家固定规则 S17：点数 &lt; 17 必须拿牌，&ge; 17（含软 17）必须停牌</li>
 *     <li>起手两张 21 点为 BlackJack，按 3:2 赔付（总返还 = 本金 + 本金 * 3 / 2）</li>
 * </ul>
 */
public class BlackjackEngine {

    private static final List<String> SUITS = List.of("S", "H", "D", "C");
    private static final List<String> RANKS = List.of(
            "A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K");

    public List<String> shuffleDeck(String serverSeedHex) {
        List<String> deck = new ArrayList<>(52);
        for (String suit : SUITS) {
            for (String rank : RANKS) {
                deck.add(suit + rank);
            }
        }
        ProvableRandom.Deriver deriver = ProvableRandom.deriver(serverSeedHex);
        for (int i = deck.size() - 1; i > 0; i--) {
            int j = deriver.nextInt("bj:" + i, i + 1);
            String tmp = deck.get(i);
            deck.set(i, deck.get(j));
            deck.set(j, tmp);
        }
        return List.copyOf(deck);
    }

    public HandEval evaluate(List<String> cards) {
        int total = 0;
        int aces = 0;
        for (String card : cards) {
            if (card == null || card.length() < 2 || "BACK".equals(card)) {
                continue;
            }
            String rank = card.substring(1);
            switch (rank) {
                case "A" -> {
                    total += 11;
                    aces++;
                }
                case "K", "Q", "J", "10" -> total += 10;
                default -> total += Integer.parseInt(rank);
            }
        }
        while (total > 21 && aces > 0) {
            total -= 10;
            aces--;
        }
        boolean soft = aces > 0;
        boolean blackjack = cards.size() == 2 && total == 21;
        boolean bust = total > 21;
        return new HandEval(total, soft, blackjack, bust);
    }

    public boolean shouldDealerHit(List<String> dealerCards) {
        return shouldDealerHit(dealerCards, RoundRules.builtIn(5).current("blackjack", 0));
    }

    public boolean shouldDealerHit(List<String> dealerCards, RoundRules.Snapshot rules) {
        HandEval value = evaluate(dealerCards);
        return value.total() < 17 || (value.total() == 17 && value.soft()
                && "HIT".equals(rules.values().required("dealerSoft17").asText()));
    }

    /**
     * 起手双方各自 2 张牌时检查是否有天胡（BlackJack）。若双方皆非 BlackJack 则返回 null，进入玩家回合。
     */
    public OutcomeResult resolveNatural(int betAmount, List<String> playerCards, List<String> dealerCards) {
        return resolveNatural(betAmount, playerCards, dealerCards, RoundRules.builtIn(5).current("blackjack", 0));
    }

    public OutcomeResult resolveNatural(int betAmount, List<String> playerCards, List<String> dealerCards,
                                        RoundRules.Snapshot rules) {
        HandEval player = evaluate(playerCards);
        HandEval dealer = evaluate(dealerCards);
        if (!player.blackjack() && !dealer.blackjack()) {
            return null;
        }
        if (player.blackjack() && dealer.blackjack()) {
            return new OutcomeResult("PUSH", betAmount);
        }
        if (player.blackjack()) {
            long profit = (long) betAmount * rules.number("blackjackProfitNumerator") / rules.number("blackjackProfitDenominator");
            int payout = (int) Math.min(Integer.MAX_VALUE, betAmount + profit);
            return new OutcomeResult("BLACKJACK", payout);
        }
        return new OutcomeResult("LOSE", 0);
    }

    /**
     * 常规比牌结算（含爆牌判断）。
     */
    public OutcomeResult resolveFinal(int betAmount, List<String> playerCards, List<String> dealerCards) {
        return resolveFinal(betAmount, playerCards, dealerCards, RoundRules.builtIn(5).current("blackjack", 0));
    }

    public OutcomeResult resolveFinal(int betAmount, List<String> playerCards, List<String> dealerCards,
                                        RoundRules.Snapshot rules) {
        HandEval player = evaluate(playerCards);
        if (player.bust()) {
            return new OutcomeResult("BUST", 0);
        }
        HandEval dealer = evaluate(dealerCards);
        if (dealer.bust() || player.total() > dealer.total()) {
            return new OutcomeResult("WIN", (int) Math.min(Integer.MAX_VALUE, (long) betAmount * rules.number("winReturn")));
        }
        if (player.total() == dealer.total()) {
            return new OutcomeResult("PUSH", betAmount);
        }
        return new OutcomeResult("LOSE", 0);
    }

    public record HandEval(int total, boolean soft, boolean blackjack, boolean bust) {
    }

    public record OutcomeResult(String outcome, int payoutAmount) {
    }
}
