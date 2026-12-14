package com.wz.baccarat;

import com.wz.common.crypto.ProvableRandom;

import java.util.ArrayList;
import com.wz.score.game.rules.RoundRules;
import java.util.List;

/**
 * 经典八副牌免佣百家乐规则引擎：
 * <ul>
 *     <li>8 副牌（416 张），每张牌按点数取个位：A=1，2~9=面值，10/J/Q/K=0</li>
 *     <li>天生例牌（起手任意一方 8 或 9 点）双方停牌不补</li>
 *     <li>否则严格执行闲家 0~5 补牌、6~7 停牌及庄家标准第三张牌补牌表</li>
 *     <li>免佣结算：庄家胜且为 6 点时返还 1.5 倍（净赢 0.5x），其余庄/闲胜返 2 倍；开和时庄/闲退本；和局 1:8；庄/闲对 1:11</li>
 * </ul>
 */
public class BaccaratEngine {

    private static final List<String> SUITS = List.of("S", "H", "D", "C");
    private static final List<String> RANKS = List.of(
            "A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K");

    public List<String> drawSixCards(String serverSeedHex) {
        List<String> shoe = new ArrayList<>(416);
        for (int deck = 0; deck < 8; deck++) {
            for (String suit : SUITS) {
                for (String rank : RANKS) {
                    shoe.add(suit + rank);
                }
            }
        }
        List<String> drawn = new ArrayList<>(6);
        for (int i = 0; i < 6; i++) {
            int remaining = shoe.size() - i;
            int pickOffset = ProvableRandom.nextInt(serverSeedHex, "bacc:" + i, remaining);
            int pickIdx = i + pickOffset;
            String picked = shoe.get(pickIdx);
            shoe.set(pickIdx, shoe.get(i));
            shoe.set(i, picked);
            drawn.add(picked);
        }
        return List.copyOf(drawn);
    }

    public DealResult deal(String serverSeedHex) {
        return dealFromCards(drawSixCards(serverSeedHex));
    }

    public DealResult dealFromCards(List<String> sixCards) {
        if (sixCards == null || sixCards.size() < 6) {
            throw new IllegalArgumentException("至少需要 6 张有序候选牌");
        }
        String c0 = sixCards.get(0);
        String c1 = sixCards.get(1);
        String c2 = sixCards.get(2);
        String c3 = sixCards.get(3);
        String c4 = sixCards.get(4);
        String c5 = sixCards.get(5);

        List<String> playerCards = new ArrayList<>(3);
        playerCards.add(c0);
        playerCards.add(c2);

        List<String> bankerCards = new ArrayList<>(3);
        bankerCards.add(c1);
        bankerCards.add(c3);

        boolean playerPair = rankOf(c0).equals(rankOf(c2));
        boolean bankerPair = rankOf(c1).equals(rankOf(c3));

        int pInit = handPoints(playerCards);
        int bInit = handPoints(bankerCards);

        if (pInit < 8 && bInit < 8) {
            if (pInit <= 5) {
                playerCards.add(c4);
                int p3Val = cardPoint(c4);
                if (shouldBankerDraw(bInit, p3Val)) {
                    bankerCards.add(c5);
                }
            } else if (bInit <= 5) {
                bankerCards.add(c4);
            }
        }

        int playerPoints = handPoints(playerCards);
        int bankerPoints = handPoints(bankerCards);
        String winner = playerPoints > bankerPoints ? "PLAYER" : (bankerPoints > playerPoints ? "BANKER" : "TIE");
        boolean bankerSix = "BANKER".equals(winner) && bankerPoints == 6;

        return new DealResult(
                List.copyOf(playerCards),
                List.copyOf(bankerCards),
                playerPoints,
                bankerPoints,
                winner,
                playerPair,
                bankerPair,
                bankerSix);
    }

    public SettledBet settleBet(BaccaratBetType type, int betAmount, DealResult deal) {
        return settleBet(type, betAmount, deal, RoundRules.builtIn(5).current("baccarat", 0));
    }

    private int returned(int amount, RoundRules.Snapshot rules, String key) {
        return rules.values().required(key).decimalValue().multiply(java.math.BigDecimal.valueOf(amount))
                .min(java.math.BigDecimal.valueOf(Integer.MAX_VALUE)).intValue();
    }

    public SettledBet settleBet(BaccaratBetType type, int betAmount, DealResult deal, RoundRules.Snapshot rules) {
        int payout = 0;
        String status = "LOST";
        switch (type) {
            case PLAYER -> {
                if ("PLAYER".equals(deal.winner())) {
                    payout = returned(betAmount, rules, "playerReturn");
                    status = "WON";
                } else if ("TIE".equals(deal.winner()) && rules.values().required("pushOnTie").asBoolean()) {
                    payout = betAmount;
                    status = "PUSH";
                }
            }
            case BANKER -> {
                if ("BANKER".equals(deal.winner())) {
                    payout = returned(betAmount, rules, deal.bankerSix() ? "bankerSixReturn" : "bankerReturn");
                    status = "WON";
                } else if ("TIE".equals(deal.winner()) && rules.values().required("pushOnTie").asBoolean()) {
                    payout = betAmount;
                    status = "PUSH";
                }
            }
            case TIE -> {
                if ("TIE".equals(deal.winner())) {
                    payout = returned(betAmount, rules, "tieReturn");
                    status = "WON";
                }
            }
            case PLAYER_PAIR -> {
                if (deal.playerPair()) {
                    payout = returned(betAmount, rules, "pairReturn");
                    status = "WON";
                }
            }
            case BANKER_PAIR -> {
                if (deal.bankerPair()) {
                    payout = returned(betAmount, rules, "pairReturn");
                    status = "WON";
                }
            }
        }
        return new SettledBet(type.name(), betAmount, payout, status);
    }

    public int cardPoint(String card) {
        String rank = rankOf(card);
        return switch (rank) {
            case "A" -> 1;
            case "10", "J", "Q", "K" -> 0;
            default -> Integer.parseInt(rank);
        };
    }

    public int handPoints(List<String> cards) {
        int sum = 0;
        for (String card : cards) {
            sum += cardPoint(card);
        }
        return sum % 10;
    }

    private boolean shouldBankerDraw(int bankerInit, int playerThirdPoint) {
        return switch (bankerInit) {
            case 0, 1, 2 -> true;
            case 3 -> playerThirdPoint != 8;
            case 4 -> playerThirdPoint >= 2 && playerThirdPoint <= 7;
            case 5 -> playerThirdPoint >= 4 && playerThirdPoint <= 7;
            case 6 -> playerThirdPoint == 6 || playerThirdPoint == 7;
            default -> false;
        };
    }

    private String rankOf(String card) {
        if (card == null || card.length() < 2) {
            throw new IllegalArgumentException("无效牌面: " + card);
        }
        return card.substring(1);
    }

    public record DealResult(
            List<String> playerCards,
            List<String> bankerCards,
            int playerPoints,
            int bankerPoints,
            String winner,
            boolean playerPair,
            boolean bankerPair,
            boolean bankerSix
    ) {
    }

    public record SettledBet(
            String betType,
            int betAmount,
            int payoutAmount,
            String status
    ) {
    }
}
