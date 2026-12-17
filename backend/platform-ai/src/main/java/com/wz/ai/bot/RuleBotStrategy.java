package com.wz.ai.bot;

import com.wz.ai.feature.HandFeatureExtractor;
import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;
import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.ai.winrate.WinRateTable;
import com.wz.common.bot.BotStyle;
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
    private final BotStyle style;
    private final Random random;

    public RuleBotStrategy(BotLevel level, long seed) {
        this(level, seed, BotStyle.NORMAL);
    }

    public RuleBotStrategy(BotLevel level, long seed, BotStyle style) {
        this.level = level;
        this.style = style == null ? BotStyle.NORMAL : style;
        this.random = new Random(seed);
    }

    @Override
    public int chooseBid(List<Card> hand, int highestBid, int bidsMade) {
        return chooseBid(hand, highestBid, bidsMade, GameMode.CLASSIC, this.style);
    }

    @Override
    public int chooseBid(List<Card> hand, int highestBid, int bidsMade, GameMode mode, BotStyle styleOverride) {
        if (hand == null || hand.isEmpty() || highestBid >= 3) {
            return 0;
        }
        BotStyle effectiveStyle = styleOverride != null ? styleOverride : this.style;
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

        if (mode == GameMode.NO_SHUFFLE) {
            strength += (bombs >= 2 ? 0.04 : -0.03);
        }

        // 只在临界牌力上区分风格，仍遵守弱牌上限和末家兜底。
        strength += switch (effectiveStyle) {
            case CONSERVATIVE -> -0.04;
            case BOLD -> 0.04;
            case NORMAL -> 0.0;
        };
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

        int[] counts = rankCounts(context.hand());
        UnseenCards unseen = new UnseenCards(context, counts);
        List<Play> ordinary = new ArrayList<>();
        List<Play> bombs = new ArrayList<>(4);
        for (Play play : candidates) {
            if (play.bomb()) {
                bombs.add(play);
            } else if (!breaksBombOrRocket(play, counts)) {
                ordinary.add(play);
            }
        }

        if (teammateLeading(context)) {
            return followTeammate(context, ordinary, bombs, unseen);
        }

        for (Play bomb : bombs) {
            if ((unseen.unbeatable(bomb) || level == BotLevel.HARD) && finishesAfter(context.hand(), bomb)) {
                return bomb;
            }
        }
        if (level == BotLevel.EASY && random.nextDouble() < 0.30) {
            return Play.pass();
        }
        if (level != BotLevel.EASY && immediateThreat(context)) {
            return block(ordinary, bombs, unseen);
        }
        // 地主刚出小牌，下家队友正好剩相应张数，给队友直接走完的机会。
        if (level != BotLevel.EASY && nextIsTeammate(context)
                && context.handSizes()[(context.seat() + 1) % 3] == context.lastPlay().length()
                && context.lastPlay().length() <= 2 && context.lastPlay().mainRank() <= Card.RANK_TEN
                && !unseen.topOfType(context.lastPlay())) {
            return Play.pass();
        }
        if (ordinary.isEmpty()) {
            return chooseBomb(context, bombs);
        }
        if (level == BotLevel.HARD) {
            return chooseHardBeat(context, ordinary, unseen);
        }

        Play chosen = ordinary.getFirst();
        // 相差四点以内能用现成单张或对子接住时，保留对子和三张，也不为此动用 2 或王。
        if (level == BotLevel.NORMAL && chosen.length() <= 2 && counts[chosen.mainRank()] > chosen.length()) {
            for (Play option : ordinary) {
                if (option.mainRank() >= Card.RANK_TWO || option.mainRank() > chosen.mainRank() + 4) {
                    break;
                }
                if (counts[option.mainRank()] == option.length()) {
                    chosen = option;
                    break;
                }
            }
        }
        int protectFrom = style == BotStyle.CONSERVATIVE ? Card.RANK_TWO : Card.RANK_SMALL_JOKER;
        if (level == BotLevel.NORMAL && style != BotStyle.BOLD && chosen.type() == PlayType.SINGLE
                && chosen.mainRank() >= protectFrom
                && context.lastPlay().mainRank() <= Card.RANK_TEN
                && minEnemyCards(context) >= 8
                && remainingRoundsAfter(context.hand(), chosen) >= 4) {
            return Play.pass();
        }
        return chosen;
    }

    private static boolean teammateLeading(BotContext context) {
        return context.landlordSeat() >= 0 && context.seat() != context.landlordSeat()
                && context.lastPlaySeat() >= 0 && context.lastPlaySeat() != context.landlordSeat()
                && context.lastPlaySeat() != context.seat();
    }

    private static boolean nextIsTeammate(BotContext context) {
        return context.landlordSeat() >= 0 && context.seat() != context.landlordSeat()
                && (context.seat() + 1) % 3 != context.landlordSeat();
    }

    private static boolean immediateThreat(BotContext context) {
        return (context.lastPlay().type() == PlayType.SINGLE && isEnemyAtCards(context, 1))
                || (context.lastPlay().type() == PlayType.PAIR && isEnemyAtCards(context, 2));
    }

    private static Play block(List<Play> ordinary, List<Play> bombs, UnseenCards unseen) {
        // 手里的最大单/对仍可能被压时，优先整炸，不能拆炸弹去顶牌。
        if (!ordinary.isEmpty()) {
            Play high = ordinary.getLast();
            if (bombs.isEmpty() || unseen.topOfType(high)) {
                return high;
            }
        }
        return bombs.isEmpty() ? Play.pass() : bombs.getFirst();
    }

    private Play followTeammate(BotContext context, List<Play> ordinary, List<Play> bombs, UnseenCards unseen) {
        // 地主已经不要，再过一次就能将牌权还给队友。
        if (level == BotLevel.EASY || (context.seat() + 1) % 3 != context.landlordSeat()
                || unseen.unbeatable(context.lastPlay())) {
            return Play.pass();
        }
        if (immediateThreat(context)) {
            return block(ordinary, bombs, unseen);
        }
        if (context.handSizes()[context.lastPlaySeat()] < 4) {
            return Play.pass();
        }
        if (level == BotLevel.HARD && minEnemyCards(context) <= 5
                && context.lastPlay().type() == PlayType.SINGLE && context.lastPlay().mainRank() <= 9) {
            int base = HandSplitter.splitForPlay(context.hand()).rounds();
            Play guard = null;
            for (Play play : ordinary) {
                if (play.mainRank() >= Card.RANK_JACK && play.mainRank() <= Card.RANK_ACE
                        && remainingRoundsAfter(context.hand(), play) <= base) {
                    guard = play;
                    if (play.mainRank() >= Card.RANK_QUEEN) {
                        break;
                    }
                }
            }
            if (guard != null) {
                return guard;
            }
        }
        if (context.lastPlay().mainRank() <= Card.RANK_JACK) {
            for (Play play : ordinary) {
                if (finishesAfter(context.hand(), play)) {
                    return play;
                }
            }
        }
        return Play.pass();
    }

    private Play chooseBomb(BotContext context, List<Play> bombs) {
        if (bombs.isEmpty()) {
            return Play.pass();
        }
        Play smallest = bombs.getFirst();
        int enemy = minEnemyCards(context);
        if (enemy <= 2 || (level != BotLevel.EASY && finishesAfter(context.hand(), smallest))) {
            return smallest;
        }
        if ((level == BotLevel.HARD || style == BotStyle.BOLD)
                && (enemy <= 4 || (context.lastPlay().length() >= 5 && enemy <= 7))
                && remainingRoundsAfter(context.hand(), smallest) <= 2) {
            return smallest;
        }
        return Play.pass();
    }

    private static boolean finishesAfter(List<Card> hand, Play play) {
        return hand.size() > play.length() && PlayParser.match(removeCards(hand, play.cards())) != null;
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
        List<Play> plays = split.plays();
        if (plays.size() == 1) {
            return plays.getFirst();
        }
        int[] counts = rankCounts(hand);
        UnseenCards unseen = new UnseenCards(context, counts);
        if (plays.size() <= 3 && (level != BotLevel.EASY || plays.size() == 2)) {
            List<Play> controls = plays.stream().filter(unseen::unbeatable).toList();
            if (controls.size() >= plays.size() - 1) {
                return controls.getFirst();
            }
        }

        EndgamePlan plan = level == BotLevel.HARD && hand.size() <= EndgamePlan.MAX_CARDS
                ? new EndgamePlan(hand) : null;
        if (plan != null && plan.rounds() == 2) {
            for (Play play : plan.choices()) {
                if (plan.after(play) == 1 && unseen.unbeatable(play)) {
                    return play;
                }
            }
        }
        // 未能排除炸弹时，仍应优先打出同型已封顶的大牌，迫使对手用炸弹抢回牌权。
        if (plays.size() <= 3 && (level != BotLevel.EASY || plays.size() == 2)) {
            List<Play> top = plays.stream().filter(p -> !p.bomb() && unseen.topOfType(p)).toList();
            if (top.size() >= plays.size() - 1) {
                return top.getFirst();
            }
        }
        if (level != BotLevel.EASY && context.landlordSeat() >= 0) {
            int next = (context.seat() + 1) % 3;
            if (nextIsTeammate(context)) {
                Play feed = feedTeammate(hand, counts, context.handSizes()[next]);
                if (feed != null) {
                    return feed;
                }
            }
            boolean single = isEnemyAtCards(context, 1);
            boolean pair = isEnemyAtCards(context, 2);
            if (single || pair) {
                // 两个农民分别报单、报双时，同时避开两个危险牌型。
                List<Play> safe = plays.stream()
                        .filter(p -> !p.bomb() && !(single && p.type() == PlayType.SINGLE)
                                && !(pair && p.type() == PlayType.PAIR)).toList();
                if (!safe.isEmpty()) {
                    return safe.stream().min(LEAD_ORDER).orElseThrow();
                }
                Play bomb = plays.stream().filter(Play::bomb).findFirst().orElse(null);
                if (bomb != null) {
                    return bomb;
                }
                return plays.stream().max(Comparator.comparingInt(Play::mainRank)).orElseThrow();
            }
        }
        if (level == BotLevel.HARD) {
            return chooseHardLead(context, plan == null ? plays : plan.choices(), counts, unseen, plan);
        }
        return plays.stream().min(LEAD_ORDER).orElseThrow();
    }

    private static Play feedTeammate(List<Card> hand, int[] counts, int nextSize) {
        if (nextSize != 1 && nextSize != 2) {
            return null;
        }
        // 给下家队友送小牌，不为喂牌拆炸、拆王炸或送出大牌。
        int high = nextSize == 1 ? Card.RANK_KING : Card.RANK_QUEEN;
        for (int rank = Card.CHAIN_MIN_RANK; rank <= high; rank++) {
            if (counts[rank] >= nextSize && counts[rank] < 4) {
                int wanted = rank;
                return PlayParser.parse(hand.stream().filter(c -> c.rank() == wanted).limit(nextSize).toList());
            }
        }
        return null;
    }

    private Play chooseHardBeat(BotContext context, List<Play> candidates, UnseenCards unseen) {
        List<Card> hand = context.hand();
        EndgamePlan plan = hand.size() <= EndgamePlan.MAX_CARDS ? new EndgamePlan(hand) : null;
        int base = plan == null ? HandSplitter.splitForPlay(hand).rounds() : plan.rounds();
        int enemy = minEnemyCards(context);
        Play best = candidates.getFirst();
        int bestScore = Integer.MAX_VALUE;
        int bestAfter = base;
        for (Play play : candidates) {
            int after = plan == null ? remainingRoundsAfter(hand, play) : plan.after(play);
            if (after == 1 && unseen.unbeatable(play)) {
                return play;
            }
            int score = after * 100 + play.mainRank() + highAttachmentCost(play);
            boolean smallGroup = play.type() == PlayType.SINGLE || play.type() == PlayType.PAIR;
            if (smallGroup && unseen.topOfType(play)) {
                score -= after <= 2 || enemy <= 4 ? 20 : 4;
            }
            if (enemy >= 7 && after >= 3 && play.mainRank() >= Card.RANK_TWO) {
                score += play.mainRank() >= Card.RANK_SMALL_JOKER ? 36 : 18;
            }
            if (score < bestScore) {
                bestScore = score;
                bestAfter = after;
                best = play;
            }
        }

        // 前期不为了跟一手小牌大拆组合，或轻易交掉最后的控制牌。
        boolean partnerNext = nextIsTeammate(context);
        if (enemy >= 6 && bestAfter >= 3 && bestAfter > base && (partnerNext || best.mainRank() >= Card.RANK_ACE)) {
            return Play.pass();
        }
        if (enemy >= 7 && bestAfter >= 3 && (bestAfter - base >= 2
                || (best.mainRank() >= Card.RANK_TWO && context.lastPlay().mainRank() <= Card.RANK_JACK
                && (bestAfter >= 4 || partnerNext)))) {
            return Play.pass();
        }
        return best;
    }

    private static Play chooseHardLead(BotContext context, List<Play> plays, int[] counts,
                                       UnseenCards unseen, EndgamePlan plan) {
        boolean guard = (context.seat() + 1) % 3 == context.landlordSeat();
        Play best = plays.getFirst();
        int bestScore = Integer.MAX_VALUE;
        for (Play play : plays) {
            if (!play.bomb() && breaksBombOrRocket(play, counts)) {
                continue;
            }
            int after = plan == null ? remainingRoundsAfter(context.hand(), play) : plan.after(play);
            int score = after * 100 + play.mainRank() + highAttachmentCost(play);
            if (play.bomb()) {
                score += 1000;
            } else if (play.length() >= 5) {
                score -= 14;
            } else if (play.length() >= 3) {
                score -= 8;
            }
            if (guard && play.type() == PlayType.SINGLE) {
                if (play.mainRank() <= 7) {
                    score += 22;
                } else if (play.mainRank() >= Card.RANK_TEN && play.mainRank() <= Card.RANK_KING) {
                    score -= 6;
                }
            }
            if (!play.bomb() && after >= 3 && play.mainRank() >= Card.RANK_TWO && unseen.topOfType(play)) {
                score += 24;
            }
            if (score < bestScore) {
                bestScore = score;
                best = play;
            }
        }
        return best;
    }

    private static int highAttachmentCost(Play play) {
        int cost = 0;
        for (Card card : play.cards()) {
            if (card.rank() >= Card.RANK_TWO && card.rank() != play.mainRank()) {
                cost += card.joker() ? 40 : 20;
            }
        }
        return cost;
    }
}
