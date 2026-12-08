package com.wz.ai.bot;

import com.wz.ai.feature.HandFeatureExtractor;
import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;
import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.ai.winrate.WinRateTable;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * 规则型 AI。按手牌牌力叫分，跟牌取最小可压制，主动出牌按拆牌结果优先甩长牌型。
 * 农民之间互相配合与顶牌，对手报单/报双时防守顶大，炸弹在关键时刻或收尾时打出。
 */
public final class RuleBotStrategy implements BotStrategy {

    private static final Comparator<Play> LEAD_ORDER = Comparator
            .comparingInt((Play play) -> play.bomb() ? 1 : 0)
            .thenComparingInt(play -> play.length() >= 3 ? 0 : 1)
            .thenComparingInt(play -> play.length() >= 3 ? -play.length() : play.mainRank())
            .thenComparingInt(play -> play.length() >= 3 ? play.mainRank() : -play.length());

    private final BotLevel level;
    private final Random random;

    public RuleBotStrategy(BotLevel level, long seed) {
        this.level = level;
        this.random = new Random(seed);
    }

    @Override
    public int chooseBid(List<Card> hand, int highestBid, int bidsMade) {
        if (hand == null || hand.isEmpty() || highestBid >= 3) {
            return 0;
        }
        HandFeatures features = HandFeatureExtractor.extract(hand);
        int[] counts = rankCounts(hand);
        int bombs = 0;
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_TWO; rank++) {
            if (counts[rank] == 4) {
                bombs++;
            }
        }
        boolean hasRocket = counts[Card.RANK_SMALL_JOKER] > 0 && counts[Card.RANK_BIG_JOKER] > 0;
        double strength = WinRateTable.heuristic(features, HandRole.LANDLORD)
                + 0.08 * bombs
                + (hasRocket ? 0.06 : 0.0);

        int desired;
        if (level == BotLevel.EASY) {
            desired = strength >= 0.78 ? 3 : strength >= 0.65 ? 2 : strength >= 0.52 ? 1 : 0;
        } else if (level == BotLevel.HARD) {
            desired = strength >= 0.70 ? 3 : strength >= 0.58 ? 2 : strength >= 0.46 ? 1 : 0;
        } else {
            desired = strength >= 0.72 ? 3 : strength >= 0.60 ? 2 : strength >= 0.48 ? 1 : 0;
        }
        if (highestBid == 0 && bidsMade >= 2) {
            desired = Math.max(desired, 1);
        }
        return desired > highestBid ? desired : 0;
    }

    @Override
    public Play choose(BotContext context) {
        if (context.hand().isEmpty()) {
            return Play.pass();
        }
        if (context.lastPlay() == null || context.lastPlay().isPass()) {
            return lead(context);
        }

        List<Play> candidates = PlayGenerator.beating(context.hand(), context.lastPlay());
        if (candidates.isEmpty()) {
            return Play.pass();
        }

        for (Play play : candidates) {
            if (play.length() == context.hand().size()) {
                return play;
            }
        }

        for (Play play : candidates) {
            if (play.type() == PlayType.ROCKET && remainingRoundsAfter(context.hand(), play) == 1) {
                return play;
            }
        }

        int[] rankCounts = rankCounts(context.hand());
        List<Play> nonBomb = new ArrayList<>(candidates.size());
        for (Play play : candidates) {
            if (!play.bomb()) {
                nonBomb.add(play);
            }
        }

        boolean teammatePlaying = context.landlordSeat() >= 0
                && context.seat() != context.landlordSeat()
                && context.lastPlaySeat() >= 0
                && context.lastPlaySeat() != context.landlordSeat()
                && context.lastPlaySeat() != context.seat();
        if (teammatePlaying) {
            if (level != BotLevel.EASY && !nonBomb.isEmpty()) {
                Play intercept = tryInterceptForOneCardLandlord(context, nonBomb, rankCounts);
                if (intercept != null) {
                    return intercept;
                }
                Play finish = tryTakeOverToFinish(context, nonBomb, rankCounts);
                if (finish != null) {
                    return finish;
                }
            }
            return Play.pass();
        }

        if (level == BotLevel.EASY && random.nextDouble() < 0.30) {
            return Play.pass();
        }

        if (!nonBomb.isEmpty()) {
            if (level == BotLevel.HARD) {
                Play hard = chooseHardBeat(context, nonBomb, rankCounts);
                if (hard != null) {
                    return hard;
                }
            }
            if (level != BotLevel.EASY
                    && context.lastPlay().type() == PlayType.SINGLE
                    && isEnemyAtCards(context, 1)) {
                Play maxClean = null;
                Play maxAny = nonBomb.get(nonBomb.size() - 1);
                for (int i = nonBomb.size() - 1; i >= 0; i--) {
                    Play candidate = nonBomb.get(i);
                    if (!breaksBombOrRocket(candidate, rankCounts)) {
                        maxClean = candidate;
                        break;
                    }
                }
                return maxClean != null ? maxClean : maxAny;
            }
            for (Play play : nonBomb) {
                if (!breaksBombOrRocket(play, rankCounts)) {
                    return play;
                }
            }
            return nonBomb.get(0);
        }

        boolean landlordAboutToWin = context.landlordSeat() >= 0
                && context.seat() != context.landlordSeat()
                && context.handSizes()[context.landlordSeat()] <= 2;
        boolean farmerAboutToWin = context.seat() == context.landlordSeat()
                && anyFarmerHasAtMost(context, 2);
        if (landlordAboutToWin || farmerAboutToWin) {
            return candidates.get(0);
        }
        if (level == BotLevel.NORMAL && anyEnemyHasAtMost(context, 4)
                && remainingRoundsAfter(context.hand(), candidates.get(0)) <= 1) {
            return candidates.get(0);
        }
        return Play.pass();
    }

    private Play tryInterceptForOneCardLandlord(BotContext context, List<Play> nonBomb, int[] rankCounts) {
        int nextSeat = (context.seat() + 1) % 3;
        if (nextSeat != context.landlordSeat() || context.handSizes()[context.landlordSeat()] != 1) {
            return null;
        }
        if (context.lastPlay().type() != PlayType.SINGLE || context.lastPlay().mainRank() > Card.RANK_KING) {
            return null;
        }
        for (int i = nonBomb.size() - 1; i >= 0; i--) {
            Play play = nonBomb.get(i);
            if (!breaksBombOrRocket(play, rankCounts) && play.mainRank() >= Card.RANK_QUEEN) {
                return play;
            }
        }
        return null;
    }

    private Play tryTakeOverToFinish(BotContext context, List<Play> nonBomb, int[] rankCounts) {
        if (context.handSizes()[context.lastPlaySeat()] < 4 || context.lastPlay().mainRank() > Card.RANK_JACK) {
            return null;
        }
        for (Play play : nonBomb) {
            if (!breaksBombOrRocket(play, rankCounts) && remainingRoundsAfter(context.hand(), play) <= 1) {
                return play;
            }
        }
        return null;
    }

    private static int remainingRoundsAfter(List<Card> hand, Play play) {
        List<Card> remaining = new ArrayList<>(hand);
        for (Card card : play.cards()) {
            remaining.remove(card);
        }
        if (remaining.isEmpty()) {
            return 0;
        }
        return HandSplitter.splitForPlay(remaining).rounds();
    }

    private static boolean isEnemyAtCards(BotContext context, int targetCount) {
        if (context.landlordSeat() < 0) {
            return false;
        }
        int[] sizes = context.handSizes();
        if (context.seat() == context.landlordSeat()) {
            for (int seat = 0; seat < sizes.length; seat++) {
                if (seat != context.landlordSeat() && sizes[seat] == targetCount) {
                    return true;
                }
            }
            return false;
        }
        return sizes[context.landlordSeat()] == targetCount;
    }

    private static boolean anyEnemyHasAtMost(BotContext context, int limit) {
        if (context.landlordSeat() < 0) {
            return false;
        }
        if (context.seat() == context.landlordSeat()) {
            return anyFarmerHasAtMost(context, limit);
        }
        return context.handSizes()[context.landlordSeat()] <= limit;
    }

    private static boolean anyFarmerHasAtMost(BotContext context, int limit) {
        int[] sizes = context.handSizes();
        for (int seat = 0; seat < sizes.length; seat++) {
            if (seat != context.landlordSeat() && sizes[seat] <= limit) {
                return true;
            }
        }
        return false;
    }

    private static int[] rankCounts(List<Card> hand) {
        int[] counts = new int[Card.RANK_BIG_JOKER + 1];
        for (Card card : hand) {
            counts[card.rank()]++;
        }
        return counts;
    }

    private static boolean breaksBombOrRocket(Play play, int[] rankCounts) {
        boolean hasRocket = rankCounts[Card.RANK_SMALL_JOKER] > 0 && rankCounts[Card.RANK_BIG_JOKER] > 0;
        for (Card card : play.cards()) {
            if (rankCounts[card.rank()] == 4) {
                return true;
            }
            if (hasRocket && card.joker()) {
                return true;
            }
        }
        return false;
    }

    private Play lead(BotContext context) {
        List<Card> hand = context.hand();
        SplitResult split = HandSplitter.splitForPlay(hand);
        if (split.plays().isEmpty()) {
            return Play.pass();
        }
        List<Play> plays = new ArrayList<>(split.plays());
        if (plays.size() == 1) {
            return plays.get(0);
        }
        if (plays.size() == 2) {
            for (Play play : plays) {
                if (play.type() == PlayType.ROCKET) {
                    return play;
                }
            }
        }

        if (level != BotLevel.EASY && context.landlordSeat() >= 0) {
            int nextSeat = (context.seat() + 1) % 3;
            boolean nextIsTeammate = context.seat() != context.landlordSeat()
                    && nextSeat != context.landlordSeat();
            if (nextIsTeammate) {
                int nextSize = context.handSizes()[nextSeat];
                if (nextSize == 1) {
                    int[] counts = rankCounts(hand);
                    Card feed = null;
                    for (Card card : hand) {
                        if (card.rank() <= Card.RANK_TEN && counts[card.rank()] < 4
                                && (feed == null || card.rank() < feed.rank())) {
                            feed = card;
                        }
                    }
                    if (feed != null) {
                        return PlayParser.parse(List.of(feed));
                    }
                } else if (nextSize == 2) {
                    Play feedPair = plays.stream()
                            .filter(play -> play.type() == PlayType.PAIR && play.mainRank() <= Card.RANK_TEN)
                            .min(Comparator.comparingInt(Play::mainRank))
                            .orElse(null);
                    if (feedPair != null) {
                        return feedPair;
                    }
                }
            }

            List<Play> nonBomb = plays.stream().filter(play -> !play.bomb()).toList();
            if (!nonBomb.isEmpty()) {
                if (isEnemyAtCards(context, 1)) {
                    List<Play> nonSingles = nonBomb.stream().filter(play -> play.length() >= 2).toList();
                    if (!nonSingles.isEmpty()) {
                        return nonSingles.stream().min(LEAD_ORDER).orElse(nonSingles.get(0));
                    }
                    return nonBomb.stream().max(Comparator.comparingInt(Play::mainRank)).orElse(nonBomb.get(0));
                }
                if (isEnemyAtCards(context, 2)) {
                    List<Play> nonPairs = nonBomb.stream().filter(play -> play.length() != 2).toList();
                    if (!nonPairs.isEmpty()) {
                        return nonPairs.stream().min(LEAD_ORDER).orElse(nonPairs.get(0));
                    }
                    return nonBomb.stream().max(Comparator.comparingInt(Play::mainRank)).orElse(nonBomb.get(0));
                }
            }
        }

        if (level == BotLevel.HARD) {
            Play hard = chooseHardLead(context, plays);
            if (hard != null) {
                return hard;
            }
        }
        plays.sort(LEAD_ORDER);
        return plays.get(0);
    }

    /**
     * 困难难度跟牌：在能压住的普通牌里，优先选择出完后剩余手数最少的方案，
     * 同等手数下保留大牌；敌方报单/报双时优先用最大的牌拦截。
     */
    private Play chooseHardBeat(BotContext context, List<Play> nonBomb, int[] rankCounts) {
        if (nonBomb.isEmpty()) {
            return null;
        }
        if (context.lastPlay() != null) {
            if (context.lastPlay().type() == PlayType.SINGLE && isEnemyAtCards(context, 1)) {
                Play max = largestClean(nonBomb, rankCounts);
                if (max != null) {
                    return max;
                }
            }
            if (context.lastPlay().type() == PlayType.PAIR && isEnemyAtCards(context, 2)) {
                Play max = largestClean(nonBomb, rankCounts);
                if (max != null) {
                    return max;
                }
            }
        }

        Play best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Play play : nonBomb) {
            if (breaksBombOrRocket(play, rankCounts)) {
                continue;
            }
            int score = remainingRoundsAfter(context.hand(), play) * 100 + play.mainRank();
            if (play.type() == PlayType.SINGLE
                    && isTopRemaining(play.mainRank(), context.playedRankCounts())) {
                score -= 10;
            }
            if (score < bestScore) {
                bestScore = score;
                best = play;
            }
        }
        return best;
    }

    /**
     * 困难难度主动出牌：选择出完后剩余手数最少的牌型，
     * 同等手数下优先长牌型并保留大牌，炸弹留到最后。
     */
    private Play chooseHardLead(BotContext context, List<Play> plays) {
        Play best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Play play : plays) {
            int score = remainingRoundsAfter(context.hand(), play) * 100 + play.mainRank();
            if (play.bomb()) {
                score += 1000;
            }
            if (score < bestScore) {
                bestScore = score;
                best = play;
            }
        }
        return best;
    }

    private static Play largestClean(List<Play> nonBomb, int[] rankCounts) {
        for (int i = nonBomb.size() - 1; i >= 0; i--) {
            Play play = nonBomb.get(i);
            if (!breaksBombOrRocket(play, rankCounts)) {
                return play;
            }
        }
        return null;
    }

    /**
     * 记牌：判断某点数以上是否已经全部出完，用于确认自己的牌是否场上最大。
     */
    private static boolean isTopRemaining(int rank, int[] playedCounts) {
        if (playedCounts == null || playedCounts.length <= Card.RANK_BIG_JOKER) {
            return false;
        }
        for (int current = rank + 1; current <= Card.RANK_BIG_JOKER; current++) {
            int total = current == Card.RANK_SMALL_JOKER || current == Card.RANK_BIG_JOKER ? 1 : 4;
            if (playedCounts[current] < total) {
                return false;
            }
        }
        return true;
    }
}
