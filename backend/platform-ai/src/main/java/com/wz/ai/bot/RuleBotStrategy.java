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
 * 规则型 AI。
 * <ul>
 *   <li>叫分：综合手牌特征、大牌控制力（王/2/A）、炸弹数与实战拆牌手数进行评估。</li>
 *   <li>主动出牌：残局优先「先大后小」必胜控场；农民下家喂牌、上家防放小单顶牌；对手报单/报双防线优先。</li>
 *   <li>跟牌决策：困难难度结合精准记牌（场上已出 + 己方手牌）、手数增量评估与适时过牌保护牌型；
 *       炸弹与王炸在收尾锁胜、防报单/报双及关键抢先手时机果断打出。</li>
 * </ul>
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
        boolean hasBigJoker = counts[Card.RANK_BIG_JOKER] > 0;
        boolean hasSmallJoker = counts[Card.RANK_SMALL_JOKER] > 0;
        boolean hasRocket = hasBigJoker && hasSmallJoker;
        int twos = counts[Card.RANK_TWO];
        int playRounds = HandSplitter.splitForPlay(hand).rounds();

        double strength = WinRateTable.heuristic(features, HandRole.LANDLORD)
                + 0.08 * bombs
                + (hasRocket ? 0.08 : (hasBigJoker ? 0.03 : 0.0))
                + (twos >= 3 ? 0.04 : 0.0)
                + (playRounds <= 6 ? 0.05 : playRounds >= 11 ? -0.05 : 0.0);

        // 既无王也无 2 且无炸弹的散牌不盲目抢高分
        if (!hasBigJoker && !hasSmallJoker && twos == 0 && bombs == 0 && playRounds >= 9) {
            strength = Math.min(strength, 0.44);
        }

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

        // 一手出完直接获胜
        for (Play play : candidates) {
            if (play.length() == context.hand().size()) {
                return play;
            }
        }

        // 王炸 + 任意一手直接锁胜
        for (Play play : candidates) {
            if (play.type() == PlayType.ROCKET && remainingRoundsAfter(context.hand(), play) == 1) {
                return play;
            }
        }

        int[] rankCounts = rankCounts(context.hand());
        List<Play> nonBomb = new ArrayList<>(candidates.size());
        List<Play> bombs = new ArrayList<>(4);
        for (Play play : candidates) {
            if (play.bomb()) {
                bombs.add(play);
            } else {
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
                Play intercept = tryInterceptForLandlord(context, nonBomb, rankCounts);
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
                return chooseHardBeat(context, nonBomb, bombs, rankCounts);
            }
            if (level != BotLevel.EASY) {
                if (context.lastPlay().type() == PlayType.SINGLE && isEnemyAtCards(context, 1)) {
                    Play maxClean = largestClean(nonBomb, rankCounts);
                    return maxClean != null ? maxClean : nonBomb.get(nonBomb.size() - 1);
                }
                if (context.lastPlay().type() == PlayType.PAIR && isEnemyAtCards(context, 2)) {
                    Play maxClean = largestClean(nonBomb, rankCounts);
                    return maxClean != null ? maxClean : nonBomb.get(nonBomb.size() - 1);
                }
            }

            Play chosen = null;
            for (Play play : nonBomb) {
                if (!breaksBombOrRocket(play, rankCounts)) {
                    chosen = play;
                    break;
                }
            }
            if (chosen == null) {
                chosen = nonBomb.get(0);
            }

            // 普通难度：敌方牌很多且己方手数还多时，不拿大小王去硬接一张小单牌
            if (level == BotLevel.NORMAL
                    && chosen.type() == PlayType.SINGLE
                    && chosen.mainRank() >= Card.RANK_SMALL_JOKER
                    && context.lastPlay().mainRank() <= Card.RANK_TEN
                    && minEnemyCards(context) >= 8
                    && remainingRoundsAfter(context.hand(), chosen) >= 4) {
                return Play.pass();
            }
            return chosen;
        }

        return chooseBombFallback(context, bombs, rankCounts);
    }

    private Play chooseBombFallback(BotContext context, List<Play> bombs, int[] rankCounts) {
        if (bombs.isEmpty()) {
            return Play.pass();
        }
        Play smallestBomb = bombs.get(0);
        boolean landlordAboutToWin = context.landlordSeat() >= 0
                && context.seat() != context.landlordSeat()
                && context.handSizes()[context.landlordSeat()] <= 2;
        boolean farmerAboutToWin = context.seat() == context.landlordSeat()
                && anyFarmerHasAtMost(context, 2);
        if (landlordAboutToWin || farmerAboutToWin) {
            return smallestBomb;
        }

        int afterBombRounds = remainingRoundsAfter(context.hand(), smallestBomb);
        if (level != BotLevel.EASY) {
            // 炸完只剩 1 手牌：直接锁胜（普通与困难均触发）
            if (afterBombRounds <= 1
                    && (anyEnemyHasAtMost(context, 5)
                    || isTopRemainingBomb(smallestBomb, rankCounts, context.playedRankCounts()))) {
                return smallestBomb;
            }
            // 困难难度：敌方牌少于等于 4 张或打出 5 张以上长牌型时，若炸完只剩 <=2 手，果断抢回牌权
            if (level == BotLevel.HARD && afterBombRounds <= 2) {
                boolean enemyDangerous = anyEnemyHasAtMost(context, 4)
                        || (context.lastPlay() != null && context.lastPlay().length() >= 5 && anyEnemyHasAtMost(context, 7));
                if (enemyDangerous) {
                    return smallestBomb;
                }
            }
        }
        return Play.pass();
    }

    /**
     * 地主上家（守门员）面对队友出的小单牌时进行顶牌拦截：
     * - 地主报单时，拦截队友 <=K 的单张，顶出最大干净单牌（>=Q）；
     * - 困难难度下，地主剩 <=5 张且队友出 <=9 的小单牌（且队友自身剩牌 >=4 张）时，用干净的 J/Q/K/A 顶门。
     */
    private Play tryInterceptForLandlord(BotContext context, List<Play> nonBomb, int[] rankCounts) {
        int nextSeat = (context.seat() + 1) % 3;
        if (nextSeat != context.landlordSeat() || context.lastPlay().type() != PlayType.SINGLE) {
            return null;
        }
        int landlordCards = context.handSizes()[context.landlordSeat()];
        if (landlordCards == 1) {
            if (context.lastPlay().mainRank() > Card.RANK_KING) {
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

        if (level == BotLevel.HARD
                && landlordCards <= 5
                && context.handSizes()[context.lastPlaySeat()] >= 4
                && context.lastPlay().mainRank() <= 9) {
            int baseRounds = HandSplitter.splitForPlay(context.hand()).rounds();
            Play bestBlock = null;
            for (Play play : nonBomb) {
                if (breaksBombOrRocket(play, rankCounts)) {
                    continue;
                }
                if (play.mainRank() >= Card.RANK_JACK && play.mainRank() <= Card.RANK_ACE
                        && remainingRoundsAfter(context.hand(), play) <= baseRounds) {
                    bestBlock = play;
                    if (play.mainRank() >= Card.RANK_QUEEN) {
                        break;
                    }
                }
            }
            return bestBlock;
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
        List<Card> remaining = removeCards(hand, play.cards());
        if (remaining.isEmpty()) {
            return 0;
        }
        return HandSplitter.splitForPlay(remaining).rounds();
    }

    private static List<Card> removeCards(List<Card> hand, List<Card> toRemove) {
        List<Card> remaining = new ArrayList<>(hand);
        for (Card card : toRemove) {
            remaining.remove(card);
        }
        return remaining;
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

    private static int minEnemyCards(BotContext context) {
        if (context.landlordSeat() < 0) {
            return 17;
        }
        int[] sizes = context.handSizes();
        if (context.seat() == context.landlordSeat()) {
            int min = Integer.MAX_VALUE;
            for (int seat = 0; seat < sizes.length; seat++) {
                if (seat != context.landlordSeat()) {
                    min = Math.min(min, sizes[seat]);
                }
            }
            return min == Integer.MAX_VALUE ? 17 : min;
        }
        return sizes[context.landlordSeat()];
    }

    private static boolean anyEnemyHasAtMost(BotContext context, int limit) {
        return minEnemyCards(context) <= limit;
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

        int[] counts = rankCounts(hand);

        // 残局「先大后小」必胜控场：只剩 2 手牌且其中一手为绝对最大牌（王炸 / 顶炸 / 记牌最大单张或对子）
        if (plays.size() == 2) {
            Play guaranteedFirst = findGuaranteedControlPlay(plays, counts, context.playedRankCounts());
            if (guaranteedFirst != null) {
                return guaranteedFirst;
            }
        }
        // 只剩 3 手牌且有王炸/顶炸组合（2 个绝对控场 + 1 手收尾）时先清大牌
        if (plays.size() == 3 && level != BotLevel.EASY) {
            long unbeatableCount = plays.stream()
                    .filter(p -> isGuaranteedControl(p, counts, context.playedRankCounts()))
                    .count();
            if (unbeatableCount >= 2) {
                Play firstControl = findGuaranteedControlPlay(plays, counts, context.playedRankCounts());
                if (firstControl != null) {
                    return firstControl;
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
                    Play feedSingle = findSmallestNonBombSingle(hand, counts);
                    if (feedSingle != null) {
                        return feedSingle;
                    }
                } else if (nextSize == 2) {
                    Play feedPair = findSmallestCleanPair(hand, plays, counts);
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
            Play hard = chooseHardLead(context, plays, counts);
            if (hard != null) {
                return hard;
            }
        }
        plays.sort(LEAD_ORDER);
        return plays.get(0);
    }

    private Play findSmallestNonBombSingle(List<Card> hand, int[] counts) {
        Card small = null;
        Card fallback = null;
        for (Card card : hand) {
            if (counts[card.rank()] == 4) {
                continue;
            }
            if (card.rank() <= Card.RANK_TEN && (small == null || card.rank() < small.rank())) {
                small = card;
            }
            if (fallback == null || card.rank() < fallback.rank()) {
                fallback = card;
            }
        }
        Card chosen = small != null ? small : fallback;
        return chosen != null ? PlayParser.parse(List.of(chosen)) : null;
    }

    private Play findSmallestCleanPair(List<Card> hand, List<Play> plays, int[] counts) {
        Play splitPair = plays.stream()
                .filter(play -> play.type() == PlayType.PAIR && play.mainRank() <= Card.RANK_QUEEN)
                .min(Comparator.comparingInt(Play::mainRank))
                .orElse(null);
        if (splitPair != null) {
            return splitPair;
        }
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_QUEEN; rank++) {
            if (counts[rank] >= 2 && counts[rank] < 4) {
                List<Card> pair = new ArrayList<>(2);
                for (Card c : hand) {
                    if (c.rank() == rank) {
                        pair.add(c);
                        if (pair.size() == 2) {
                            return PlayParser.parse(pair);
                        }
                    }
                }
            }
        }
        return null;
    }

    private Play findGuaranteedControlPlay(List<Play> plays, int[] myCounts, int[] playedCounts) {
        for (Play play : plays) {
            if (play.type() == PlayType.ROCKET) {
                return play;
            }
        }
        for (Play play : plays) {
            if (play.type() == PlayType.BOMB && isTopRemainingBomb(play, myCounts, playedCounts)) {
                return play;
            }
        }
        for (Play play : plays) {
            if (isGuaranteedControl(play, myCounts, playedCounts)) {
                return play;
            }
        }
        return null;
    }

    private boolean isGuaranteedControl(Play play, int[] myCounts, int[] playedCounts) {
        if (play.type() == PlayType.ROCKET) {
            return true;
        }
        if (play.type() == PlayType.BOMB) {
            return isTopRemainingBomb(play, myCounts, playedCounts);
        }
        if (play.type() == PlayType.SINGLE) {
            return isTopRemainingSingle(play.mainRank(), myCounts, playedCounts);
        }
        if (play.type() == PlayType.PAIR) {
            return isTopRemainingPair(play.mainRank(), myCounts, playedCounts);
        }
        return false;
    }

    /**
     * 困难难度跟牌：综合考量剩余手数、牌型完整度、记牌控场与大牌保护，
     * 必要时主动过牌保留组合，敌方报单/报双时优先用最大牌拦截。
     */
    private Play chooseHardBeat(BotContext context, List<Play> nonBomb, List<Play> bombs, int[] rankCounts) {
        if (context.lastPlay() != null) {
            if (context.lastPlay().type() == PlayType.SINGLE && isEnemyAtCards(context, 1)) {
                Play max = largestClean(nonBomb, rankCounts);
                if (max != null) {
                    return max;
                }
                return nonBomb.get(nonBomb.size() - 1);
            }
            if (context.lastPlay().type() == PlayType.PAIR && isEnemyAtCards(context, 2)) {
                Play max = largestClean(nonBomb, rankCounts);
                if (max != null) {
                    return max;
                }
                return nonBomb.get(nonBomb.size() - 1);
            }
        }

        int baseRounds = HandSplitter.splitForPlay(context.hand()).rounds();
        int enemyMin = minEnemyCards(context);
        boolean nextIsTeammate = context.landlordSeat() >= 0
                && context.seat() != context.landlordSeat()
                && ((context.seat() + 1) % 3) != context.landlordSeat();

        Play best = null;
        int bestScore = Integer.MAX_VALUE;
        int bestDeltaRounds = 0;
        int bestAfterRounds = baseRounds;

        for (Play play : nonBomb) {
            if (breaksBombOrRocket(play, rankCounts)) {
                continue;
            }
            int afterRounds = remainingRoundsAfter(context.hand(), play);
            int deltaRounds = afterRounds - baseRounds;
            int score = afterRounds * 100 + play.mainRank();

            if (deltaRounds > 0) {
                score += deltaRounds * 45;
            }
            if (play.type() == PlayType.SINGLE
                    && isTopRemainingSingle(play.mainRank(), rankCounts, context.playedRankCounts())) {
                score -= 12;
            } else if (play.type() == PlayType.PAIR
                    && isTopRemainingPair(play.mainRank(), rankCounts, context.playedRankCounts())) {
                score -= 10;
            }
            // 前期敌方手牌充裕时，尽量保留 2 与大小王
            if (enemyMin >= 7 && afterRounds >= 3 && play.mainRank() >= Card.RANK_TWO) {
                score += play.mainRank() >= Card.RANK_SMALL_JOKER ? 36 : 18;
            }

            if (score < bestScore) {
                bestScore = score;
                best = play;
                bestDeltaRounds = deltaRounds;
                bestAfterRounds = afterRounds;
            }
        }

        if (best == null) {
            return chooseBombFallback(context, bombs, rankCounts);
        }

        // 适时过牌保护牌型：敌方手牌还很多且跟牌代价过高（严重拆散结构或拿王/2接小牌）
        if (enemyMin >= 7 && bestAfterRounds >= 3) {
            boolean wrecksHand = bestDeltaRounds >= 2;
            boolean wastesHighControl = best.mainRank() >= Card.RANK_TWO
                    && context.lastPlay() != null
                    && context.lastPlay().mainRank() <= Card.RANK_JACK
                    && (bestAfterRounds >= 4 || nextIsTeammate);
            if (wrecksHand || wastesHighControl) {
                return Play.pass();
            }
        }
        return best;
    }

    /**
     * 困难难度主动出牌：
     * - 选择出完后剩余手数最少的牌型，同等手数下优先长牌型、避开给地主送小单牌，炸弹留到最后。
     */
    private Play chooseHardLead(BotContext context, List<Play> plays, int[] myCounts) {
        boolean guardBeforeLandlord = context.landlordSeat() >= 0
                && context.seat() != context.landlordSeat()
                && ((context.seat() + 1) % 3) == context.landlordSeat();

        Play best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Play play : plays) {
            int afterRounds = remainingRoundsAfter(context.hand(), play);
            int score = afterRounds * 100 + play.mainRank();
            if (play.bomb()) {
                score += 1000;
            } else if (play.length() >= 5) {
                score -= 14;
            } else if (play.length() >= 3) {
                score -= 8;
            }
            // 地主上家主动出牌时，避免直接给地主送 3~7 的极小单牌，优先走组合或中等顶牌
            if (guardBeforeLandlord && !play.bomb() && play.type() == PlayType.SINGLE) {
                if (play.mainRank() <= 7) {
                    score += 22;
                } else if (play.mainRank() >= Card.RANK_TEN && play.mainRank() <= Card.RANK_KING) {
                    score -= 6;
                }
            }
            // 手数还多时保留绝对最大单牌/对子控场，不要开局就交掉大王或 2
            if (!play.bomb() && afterRounds >= 3 && play.mainRank() >= Card.RANK_TWO
                    && isGuaranteedControl(play, myCounts, context.playedRankCounts())) {
                score += 24;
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
     * 记牌（单张）：结合「场上已出」与「自己手牌」，判断是否已经没有任何对手持有更大的单牌。
     */
    private static boolean isTopRemainingSingle(int rank, int[] myCounts, int[] playedCounts) {
        if (playedCounts == null || playedCounts.length <= Card.RANK_BIG_JOKER) {
            return false;
        }
        for (int current = rank + 1; current <= Card.RANK_BIG_JOKER; current++) {
            int total = current == Card.RANK_SMALL_JOKER || current == Card.RANK_BIG_JOKER ? 1 : 4;
            int known = playedCounts[current] + (myCounts != null ? myCounts[current] : 0);
            if (known < total) {
                return false;
            }
        }
        return true;
    }

    /**
     * 记牌（对子）：判断是否已经没有任何对手能凑出更大的对子。
     */
    private static boolean isTopRemainingPair(int rank, int[] myCounts, int[] playedCounts) {
        if (playedCounts == null || playedCounts.length <= Card.RANK_BIG_JOKER) {
            return false;
        }
        for (int current = rank + 1; current <= Card.RANK_TWO; current++) {
            int known = playedCounts[current] + (myCounts != null ? myCounts[current] : 0);
            if (4 - known >= 2) {
                return false;
            }
        }
        return true;
    }

    /**
     * 记牌（炸弹）：判断场上是否既无对手能凑出王炸，也无对手能凑出更大的四张炸弹。
     */
    private static boolean isTopRemainingBomb(Play bomb, int[] myCounts, int[] playedCounts) {
        if (bomb.type() == PlayType.ROCKET) {
            return true;
        }
        if (bomb.type() != PlayType.BOMB || playedCounts == null || playedCounts.length <= Card.RANK_BIG_JOKER) {
            return false;
        }
        int unknownSmall = 1 - (playedCounts[Card.RANK_SMALL_JOKER] + myCounts[Card.RANK_SMALL_JOKER]);
        int unknownBig = 1 - (playedCounts[Card.RANK_BIG_JOKER] + myCounts[Card.RANK_BIG_JOKER]);
        if (unknownSmall > 0 && unknownBig > 0) {
            return false;
        }
        for (int current = bomb.mainRank() + 1; current <= Card.RANK_TWO; current++) {
            int known = playedCounts[current] + myCounts[current];
            if (4 - known >= 4) {
                return false;
            }
        }
        return true;
    }
}
