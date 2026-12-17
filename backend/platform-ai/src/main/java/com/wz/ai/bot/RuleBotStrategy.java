package com.wz.ai.bot;

import com.wz.ai.feature.HandFeatureExtractor;
import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;
import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.ai.winrate.WinRateTable;
import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.GameMode;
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
 *   <li>叫分：综合手牌特征、大牌控制力（王/2/A）、炸弹数、长牌型完整度与散牌惩罚，适配经典/不洗牌模式与人设风格。</li>
 *   <li>主动出牌：支持整手直出与 2~3 手残局「先控后走」求解；利用对手手牌上限与记牌识别绝对不可压牌型；
 *       农民下家喂牌、上家守门顶单/顶对防放小牌。</li>
 *   <li>跟牌决策：困难难度结合记牌（含己方手牌与剩余对手牌数）、实战拆牌代价评估、防拆对/拆顺与适时过牌；
 *       炸弹与王炸在锁胜、防报单/报双及关键抢先手时机按人设风格果断打出。</li>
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
        return chooseBid(hand, highestBid, bidsMade, GameMode.CLASSIC, BotStyle.NORMAL);
    }

    @Override
    public int chooseBid(List<Card> hand, int highestBid, int bidsMade, GameMode mode, BotStyle style) {
        if (hand == null || hand.isEmpty() || highestBid >= 3) {
            return 0;
        }
        GameMode effectiveMode = mode == null ? GameMode.CLASSIC : mode;
        BotStyle effectiveStyle = style == null ? BotStyle.NORMAL : style;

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

        SplitResult playSplit = HandSplitter.splitForPlay(hand);
        int playRounds = playSplit.rounds();
        int longCombos = 0;
        int smallSingles = 0;
        for (Play play : playSplit.plays()) {
            if (!play.bomb() && play.length() >= 5) {
                longCombos++;
            } else if (play.type() == PlayType.SINGLE && play.mainRank() <= 9) {
                smallSingles++;
            }
        }

        double strength = WinRateTable.heuristic(features, HandRole.LANDLORD)
                + 0.08 * bombs
                + (hasRocket ? 0.08 : (hasBigJoker ? 0.03 : 0.0))
                + (twos >= 3 ? 0.04 : 0.0)
                + (playRounds <= 6 ? 0.05 : playRounds >= 11 ? -0.05 : 0.0)
                + Math.min(2, longCombos) * 0.025
                - Math.max(0, smallSingles - 2) * 0.02;

        // 不洗牌模式炸弹密集，若缺乏多炸或王炸则提高叫分门槛避免硬抢被反炸
        if (effectiveMode == GameMode.NO_SHUFFLE) {
            strength -= (bombs >= 2 || hasRocket) ? 0.02 : 0.06;
        }
        if (effectiveStyle == BotStyle.BOLD) {
            strength += 0.04;
        } else if (effectiveStyle == BotStyle.CONSERVATIVE) {
            strength -= 0.04;
        }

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
            if (level != BotLevel.EASY) {
                if (!nonBomb.isEmpty()) {
                    Play intercept = tryInterceptForLandlord(context, nonBomb, rankCounts);
                    if (intercept != null) {
                        return intercept;
                    }
                    Play finish = tryTakeOverToFinish(context, nonBomb, rankCounts);
                    if (finish != null) {
                        return finish;
                    }
                }
                if (level == BotLevel.HARD && !bombs.isEmpty()) {
                    Play emergencyBomb = tryEmergencyBombTeammateForLandlord(context, bombs);
                    if (emergencyBomb != null) {
                        return emergencyBomb;
                    }
                }
            }
            return Play.pass();
        }

        // 王炸 + 任意一手直接锁胜
        for (Play play : bombs) {
            if (play.type() == PlayType.ROCKET && isOnePlayRemaining(context.hand(), play)) {
                return play;
            }
        }
        // 困难难度：绝对不可压的顶炸 + 任意一手直接锁胜
        if (level == BotLevel.HARD) {
            for (Play play : bombs) {
                if (play.type() == PlayType.BOMB
                        && isOnePlayRemaining(context.hand(), play)
                        && isUnbeatableAgainstEnemies(play, context, rankCounts)) {
                    return play;
                }
            }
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
                    || isUnbeatableAgainstEnemies(smallestBomb, context, rankCounts))) {
                return smallestBomb;
            }
            if (level == BotLevel.HARD) {
                BotStyle style = context.style();
                if (afterBombRounds <= 2) {
                    int dangerLimit = style == BotStyle.BOLD ? 6 : style == BotStyle.CONSERVATIVE ? 3 : 4;
                    boolean enemyDangerous = anyEnemyHasAtMost(context, dangerLimit)
                            || (context.lastPlay() != null
                            && context.lastPlay().length() >= (style == BotStyle.BOLD ? 4 : 5)
                            && anyEnemyHasAtMost(context, style == BotStyle.BOLD ? 9 : 7));
                    if (enemyDangerous) {
                        return smallestBomb;
                    }
                } else if (style == BotStyle.BOLD && afterBombRounds <= 3
                        && context.lastPlay() != null
                        && context.lastPlay().length() >= 6
                        && anyEnemyHasAtMost(context, 5)) {
                    return smallestBomb;
                }
            }
        }
        return Play.pass();
    }

    /**
     * 地主上家（守门员）面对队友出的小单牌/小对子时进行顶牌拦截：
     * - 地主报单时，拦截队友 <=K 的单张，顶出最大干净单牌（>=Q）；
     * - 地主报双时，拦截队友 <=Q 的对子，顶出最大干净对子（>=Q）；
     * - 困难难度下，地主残局（<=5 张单牌防线 / <=4 张对子防线）时用干净中高牌顶门。
     */
    private Play tryInterceptForLandlord(BotContext context, List<Play> nonBomb, int[] rankCounts) {
        int nextSeat = (context.seat() + 1) % 3;
        if (nextSeat != context.landlordSeat()) {
            return null;
        }
        int landlordCards = context.handSizes()[context.landlordSeat()];
        PlayType lastType = context.lastPlay().type();

        if (lastType == PlayType.SINGLE) {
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

        if (lastType == PlayType.PAIR) {
            if (landlordCards == 2) {
                if (context.lastPlay().mainRank() > Card.RANK_QUEEN) {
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
                    && landlordCards <= 4
                    && context.handSizes()[context.lastPlaySeat()] >= 5
                    && context.lastPlay().mainRank() <= 8) {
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
        }
        return null;
    }

    /**
     * 极端止损：下家是报单/报双的地主，队友扔了极小单/对且己方无干净大牌顶门，用炸弹拦截防地主直接跑完。
     */
    private Play tryEmergencyBombTeammateForLandlord(BotContext context, List<Play> bombs) {
        int nextSeat = (context.seat() + 1) % 3;
        if (nextSeat != context.landlordSeat()) {
            return null;
        }
        int landlordCards = context.handSizes()[context.landlordSeat()];
        Play last = context.lastPlay();
        boolean lethalSingle = landlordCards == 1 && last.type() == PlayType.SINGLE && last.mainRank() <= Card.RANK_TEN;
        boolean lethalPair = landlordCards == 2 && last.type() == PlayType.PAIR && last.mainRank() <= Card.RANK_TEN;
        if (!lethalSingle && !lethalPair) {
            return null;
        }
        Play bomb = bombs.get(0);
        int afterRounds = remainingRoundsAfter(context.hand(), bomb);
        if (afterRounds <= 2) {
            return bomb;
        }
        return null;
    }

    private Play tryTakeOverToFinish(BotContext context, List<Play> nonBomb, int[] rankCounts) {
        int teammateCards = context.handSizes()[context.lastPlaySeat()];
        if (teammateCards < 4) {
            return null;
        }
        if (context.lastPlay().mainRank() <= Card.RANK_JACK) {
            for (Play play : nonBomb) {
                if (!breaksBombOrRocket(play, rankCounts) && isOnePlayRemaining(context.hand(), play)) {
                    return play;
                }
            }
        }
        if (level == BotLevel.HARD && teammateCards >= 5 && context.lastPlay().mainRank() <= Card.RANK_QUEEN) {
            for (Play play : nonBomb) {
                if (breaksBombOrRocket(play, rankCounts)) {
                    continue;
                }
                List<Card> remaining = removeCards(context.hand(), play.cards());
                SplitResult afterSplit = HandSplitter.splitForPlay(remaining);
                if (afterSplit.rounds() == 2) {
                    int[] remCounts = rankCounts(remaining);
                    if (findBestGuaranteedControl(afterSplit.plays(), context, remCounts) != null) {
                        return play;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isOnePlayRemaining(List<Card> hand, Play play) {
        List<Card> remaining = removeCards(hand, play.cards());
        if (remaining.isEmpty()) {
            return true;
        }
        if (tryParsePlay(remaining) != null) {
            return true;
        }
        return HandSplitter.splitForPlay(remaining).rounds() <= 1;
    }

    private static int remainingRoundsAfter(List<Card> hand, Play play) {
        List<Card> remaining = removeCards(hand, play.cards());
        if (remaining.isEmpty()) {
            return 0;
        }
        if (tryParsePlay(remaining) != null) {
            return 1;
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

    private static Play tryParsePlay(List<Card> cards) {
        if (cards == null || cards.isEmpty() || cards.size() > 20) {
            return null;
        }
        try {
            return PlayParser.parse(cards);
        } catch (BizException ignored) {
            return null;
        }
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

    private static int maxEnemyCards(BotContext context) {
        if (context.landlordSeat() < 0) {
            return 17;
        }
        int[] sizes = context.handSizes();
        if (context.seat() == context.landlordSeat()) {
            int max = 0;
            for (int seat = 0; seat < sizes.length; seat++) {
                if (seat != context.landlordSeat()) {
                    max = Math.max(max, sizes[seat]);
                }
            }
            return max;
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
        // 整手牌本身就是合法单手牌型（如四带二、飞机带翅膀、长顺子）时直接一手获胜
        Play allInOne = tryParsePlay(hand);
        if (allInOne != null) {
            return allInOne;
        }

        SplitResult split = HandSplitter.splitForPlay(hand);
        if (split.plays().isEmpty()) {
            return Play.pass();
        }
        List<Play> plays = new ArrayList<>(split.plays());
        if (plays.size() == 1) {
            return plays.get(0);
        }

        int[] counts = rankCounts(hand);

        if (level == BotLevel.HARD) {
            Play solved = solveEndgameLead(context, plays, counts);
            if (solved != null) {
                return solved;
            }
        } else {
            // 普通/简易：残局两手牌「先大后小」必胜控场
            if (plays.size() == 2) {
                Play guaranteedFirst = findGuaranteedControlPlay(plays, counts, context.playedRankCounts());
                if (guaranteedFirst != null) {
                    return guaranteedFirst;
                }
            }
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

    /**
     * 困难难度残局求解器：
     * 1) 若某手绝对控场牌打出后，剩余手牌可直接合并为合法一手（如 王 + 四带二），立即先打控场；
     * 2) 剩 2 手且存在绝对控场/不可压牌型（含长度超过对手上限且敌无炸），先大后小必胜；
     * 3) 剩 3 手且拥有 >=2 手绝对控场牌型，优先先出非炸弹控场再收尾。
     */
    private Play solveEndgameLead(BotContext context, List<Play> plays, int[] myCounts) {
        if (context.hand().size() <= 12) {
            Play bestTwoStep = null;
            for (Play play : plays) {
                if (!isGuaranteedControlOrUnbeatable(play, context, myCounts)) {
                    continue;
                }
                List<Card> remaining = removeCards(context.hand(), play.cards());
                if (tryParsePlay(remaining) != null) {
                    if (bestTwoStep == null || compareControlPreference(play, bestTwoStep) < 0) {
                        bestTwoStep = play;
                    }
                }
            }
            if (bestTwoStep != null) {
                return bestTwoStep;
            }
        }
        if (plays.size() == 2) {
            Play first = findBestGuaranteedControl(plays, context, myCounts);
            if (first != null) {
                return first;
            }
        }
        if (plays.size() == 3) {
            long unbeatableCount = plays.stream()
                    .filter(p -> isGuaranteedControlOrUnbeatable(p, context, myCounts))
                    .count();
            if (unbeatableCount >= 2) {
                Play first = findBestGuaranteedControl(plays, context, myCounts);
                if (first != null) {
                    return first;
                }
            }
        }
        return null;
    }

    private Play findBestGuaranteedControl(List<Play> plays, BotContext context, int[] myCounts) {
        Play best = null;
        for (Play play : plays) {
            if (!isGuaranteedControlOrUnbeatable(play, context, myCounts)) {
                continue;
            }
            if (best == null || compareControlPreference(play, best) < 0) {
                best = play;
            }
        }
        return best;
    }

    /**
     * 控场牌先出顺序：优先打非炸弹绝对控场（高点数/长牌型优先），其次打王炸，再次打顶炸。
     */
    private static int compareControlPreference(Play a, Play b) {
        int aTier = !a.bomb() ? 0 : (a.type() == PlayType.ROCKET ? 1 : 2);
        int bTier = !b.bomb() ? 0 : (b.type() == PlayType.ROCKET ? 1 : 2);
        if (aTier != bTier) {
            return Integer.compare(aTier, bTier);
        }
        if (a.mainRank() != b.mainRank()) {
            return Integer.compare(b.mainRank(), a.mainRank());
        }
        return Integer.compare(b.length(), a.length());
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

    private boolean isGuaranteedControlOrUnbeatable(Play play, BotContext context, int[] myCounts) {
        if (isUnbeatableAgainstEnemies(play, context, myCounts)) {
            return true;
        }
        int[] played = context.playedRankCounts();
        if (isGuaranteedControl(play, myCounts, played)) {
            return true;
        }
        return switch (play.type()) {
            case TRIPLE, TRIPLE_WITH_SINGLE, TRIPLE_WITH_PAIR ->
                    isTopRemainingMulti(play.mainRank(), 3, myCounts, played);
            case STRAIGHT -> isTopRemainingChain(play.mainRank(), play.length(), 1, myCounts, played);
            case CONSECUTIVE_PAIRS -> isTopRemainingChain(play.mainRank(), play.length() / 2, 2, myCounts, played);
            case PLANE -> isTopRemainingChain(play.mainRank(), play.length() / 3, 3, myCounts, played);
            case PLANE_WITH_SINGLES -> isTopRemainingChain(play.mainRank(), play.length() / 4, 3, myCounts, played);
            case PLANE_WITH_PAIRS -> isTopRemainingChain(play.mainRank(), play.length() / 5, 3, myCounts, played);
            default -> false;
        };
    }

    /**
     * 基于可观测牌面判断该手牌是否对全部对手绝对不可被压过：
     * - 王炸必不可压；
     * - 炸弹在敌手不可能持王炸且不可能持更大四张炸弹（含手牌不足 4 张）时不可压；
     * - 非炸弹在敌方无炸弹可能且所有敌手剩余张数严格小于该牌长度时不可压。
     */
    private boolean isUnbeatableAgainstEnemies(Play play, BotContext context, int[] myCounts) {
        if (play.type() == PlayType.ROCKET) {
            return true;
        }
        int maxEnemy = maxEnemyCards(context);
        int[] played = context.playedRankCounts();
        if (play.type() == PlayType.BOMB) {
            if (maxEnemy < 2) {
                return true;
            }
            if (canEnemyHoldRocket(maxEnemy, myCounts, played)) {
                return false;
            }
            if (maxEnemy < 4) {
                return true;
            }
            return isTopRemainingFourBomb(play.mainRank(), myCounts, played);
        }
        if (play.length() > maxEnemy && !enemyMayHaveBomb(context, myCounts)) {
            return true;
        }
        return false;
    }

    private boolean enemyMayHaveBomb(BotContext context, int[] myCounts) {
        int maxEnemy = maxEnemyCards(context);
        if (maxEnemy < 2) {
            return false;
        }
        int[] played = context.playedRankCounts();
        if (canEnemyHoldRocket(maxEnemy, myCounts, played)) {
            return true;
        }
        if (maxEnemy < 4) {
            return false;
        }
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_TWO; rank++) {
            int known = played[rank] + myCounts[rank];
            if (4 - known >= 4) {
                return true;
            }
        }
        return false;
    }

    private static boolean canEnemyHoldRocket(int maxEnemy, int[] myCounts, int[] played) {
        if (maxEnemy < 2 || played == null || played.length <= Card.RANK_BIG_JOKER) {
            return maxEnemy >= 2;
        }
        int unknownSmall = 1 - (played[Card.RANK_SMALL_JOKER] + myCounts[Card.RANK_SMALL_JOKER]);
        int unknownBig = 1 - (played[Card.RANK_BIG_JOKER] + myCounts[Card.RANK_BIG_JOKER]);
        return unknownSmall > 0 && unknownBig > 0;
    }

    /**
     * 困难难度跟牌：综合考量剩余手数、实战拆牌结构评分、防拆对/拆三、记牌控场与大牌保护，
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
        boolean bestBreaksStructure = false;

        for (Play play : nonBomb) {
            if (breaksBombOrRocket(play, rankCounts)) {
                continue;
            }
            List<Card> remaining = removeCards(context.hand(), play.cards());
            SplitResult afterSplit = HandSplitter.splitForPlay(remaining);
            boolean singleFinish = !remaining.isEmpty() && tryParsePlay(remaining) != null;
            int afterRounds = singleFinish ? 1 : afterSplit.rounds();
            int deltaRounds = afterRounds - baseRounds;
            int score = (singleFinish ? 90 : HandSplitter.evaluate(afterSplit)) + play.mainRank();

            if (deltaRounds > 0) {
                score += deltaRounds * 45;
            }

            boolean breaksPairOrTriple = false;
            if (enemyMin >= 5 && afterRounds >= 2) {
                if (play.type() == PlayType.SINGLE && rankCounts[play.mainRank()] == 2) {
                    score += 24;
                    breaksPairOrTriple = true;
                } else if (play.type() == PlayType.SINGLE && rankCounts[play.mainRank()] == 3) {
                    score += 36;
                    breaksPairOrTriple = true;
                } else if (play.type() == PlayType.PAIR && rankCounts[play.mainRank()] == 3) {
                    score += 28;
                    breaksPairOrTriple = true;
                }
            }

            if (play.type() == PlayType.SINGLE
                    && isTopRemainingSingle(play.mainRank(), rankCounts, context.playedRankCounts())) {
                score -= 12;
            } else if (play.type() == PlayType.PAIR
                    && isTopRemainingPair(play.mainRank(), rankCounts, context.playedRankCounts())) {
                score -= 10;
            } else if (isGuaranteedControlOrUnbeatable(play, context, rankCounts)) {
                score -= 10;
            }

            if (afterRounds == 1 && !afterSplit.plays().isEmpty()) {
                int[] remCounts = rankCounts(remaining);
                Play finisher = singleFinish ? tryParsePlay(remaining) : afterSplit.plays().get(0);
                if (isGuaranteedControlOrUnbeatable(play, context, rankCounts)
                        || (finisher != null && isGuaranteedControlOrUnbeatable(finisher, context, remCounts))) {
                    score -= 48;
                }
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
                bestBreaksStructure = breaksPairOrTriple;
            }
        }

        if (best == null) {
            return chooseBombFallback(context, bombs, rankCounts);
        }

        // 若跟牌严重破坏牌型但敌方已经很危险，优先考虑炸弹抢权
        if (bestDeltaRounds >= 2 && enemyMin <= 4 && !bombs.isEmpty()) {
            Play bomb = chooseBombFallback(context, bombs, rankCounts);
            if (!bomb.isPass()) {
                return bomb;
            }
        }

        // 适时过牌保护牌型：敌方手牌还很多且跟牌代价过高（严重拆散结构或拿王/2接小牌）
        if (enemyMin >= 7 && bestAfterRounds >= 3) {
            BotStyle style = context.style();
            boolean wrecksHand = bestDeltaRounds >= 2
                    || (style == BotStyle.CONSERVATIVE && bestDeltaRounds >= 1 && bestBreaksStructure);
            int smallCeiling = style == BotStyle.BOLD ? Card.RANK_TEN
                    : style == BotStyle.CONSERVATIVE ? Card.RANK_QUEEN : Card.RANK_JACK;
            int minRoundsForSave = style == BotStyle.BOLD ? 5 : 4;
            boolean wastesHighControl = best.mainRank() >= Card.RANK_TWO
                    && context.lastPlay() != null
                    && context.lastPlay().mainRank() <= smallCeiling
                    && (bestAfterRounds >= minRoundsForSave || nextIsTeammate);
            if (wrecksHand || wastesHighControl) {
                return Play.pass();
            }
        }
        return best;
    }

    /**
     * 困难难度主动出牌：
     * - 综合评估出完后剩余拆牌质量、优先长牌型、地主上家防送小单/小对、下家队友接近收尾时适度助攻，炸弹留到最后。
     */
    private Play chooseHardLead(BotContext context, List<Play> plays, int[] myCounts) {
        int nextSeat = (context.seat() + 1) % 3;
        boolean guardBeforeLandlord = context.landlordSeat() >= 0
                && context.seat() != context.landlordSeat()
                && nextSeat == context.landlordSeat();
        boolean nextIsTeammate = context.landlordSeat() >= 0
                && context.seat() != context.landlordSeat()
                && nextSeat != context.landlordSeat();
        int landlordCards = context.landlordSeat() >= 0 ? context.handSizes()[context.landlordSeat()] : 17;
        int teammateCards = nextIsTeammate ? context.handSizes()[nextSeat] : 17;

        Play best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Play play : plays) {
            List<Card> remaining = removeCards(context.hand(), play.cards());
            SplitResult afterSplit = HandSplitter.splitForPlay(remaining);
            int afterRounds = afterSplit.rounds();
            int score = HandSplitter.evaluate(afterSplit) + play.mainRank();
            if (play.bomb()) {
                score += 1000;
            } else if (play.length() >= 5) {
                score -= 16;
            } else if (play.length() >= 3) {
                score -= 10;
            }
            // 地主上家主动出牌时，避免直接给地主送小单牌或残局小对子，优先走组合或中等顶牌
            if (guardBeforeLandlord && !play.bomb()) {
                if (play.type() == PlayType.SINGLE) {
                    int smallLimit = landlordCards <= 5 ? 9 : 7;
                    if (play.mainRank() <= smallLimit) {
                        score += landlordCards <= 5 ? 28 : 22;
                    } else if (play.mainRank() >= Card.RANK_TEN && play.mainRank() <= Card.RANK_KING) {
                        score -= 8;
                    }
                } else if (play.type() == PlayType.PAIR && landlordCards <= 5 && play.mainRank() <= 8) {
                    score += 18;
                }
            }
            // 下家队友只剩 <=4 张而己方手数还多时，倾向打小单/小对帮助队友接牌收尾
            if (nextIsTeammate && teammateCards <= 4 && plays.size() >= 4 && !play.bomb()) {
                if ((play.type() == PlayType.SINGLE || play.type() == PlayType.PAIR) && play.mainRank() <= 8) {
                    score -= 18;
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
        return isTopRemainingMulti(rank, 2, myCounts, playedCounts);
    }

    private static boolean isTopRemainingMulti(int rank, int needed, int[] myCounts, int[] playedCounts) {
        if (playedCounts == null || playedCounts.length <= Card.RANK_BIG_JOKER) {
            return false;
        }
        for (int current = rank + 1; current <= Card.RANK_TWO; current++) {
            int known = playedCounts[current] + (myCounts != null ? myCounts[current] : 0);
            if (4 - known >= needed) {
                return false;
            }
        }
        return true;
    }

    private static boolean isTopRemainingChain(int maxRank, int span, int perRank, int[] myCounts, int[] playedCounts) {
        if (maxRank >= Card.CHAIN_MAX_RANK) {
            return true;
        }
        if (playedCounts == null || playedCounts.length <= Card.RANK_BIG_JOKER) {
            return false;
        }
        for (int end = maxRank + 1; end <= Card.CHAIN_MAX_RANK; end++) {
            int start = end - span + 1;
            if (start < Card.CHAIN_MIN_RANK) {
                continue;
            }
            boolean windowPossible = true;
            for (int r = start; r <= end; r++) {
                int known = playedCounts[r] + (myCounts != null ? myCounts[r] : 0);
                if (4 - known < perRank) {
                    windowPossible = false;
                    break;
                }
            }
            if (windowPossible) {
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
        if (canEnemyHoldRocket(2, myCounts, playedCounts)) {
            return false;
        }
        return isTopRemainingFourBomb(bomb.mainRank(), myCounts, playedCounts);
    }

    private static boolean isTopRemainingFourBomb(int bombRank, int[] myCounts, int[] playedCounts) {
        for (int current = bombRank + 1; current <= Card.RANK_TWO; current++) {
            int known = playedCounts[current] + myCounts[current];
            if (4 - known >= 4) {
                return false;
            }
        }
        return true;
    }
}
