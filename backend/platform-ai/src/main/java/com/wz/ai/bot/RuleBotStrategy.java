package com.wz.ai.bot;

import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * 规则型 AI。跟牌取最小可压制，主动出牌按拆牌结果优先甩长牌型。
 * 农民之间互相让牌，炸弹只在对手快走完时才用。
 */
public final class RuleBotStrategy implements BotStrategy {

    private final BotLevel level;
    private final Random random;

    public RuleBotStrategy(BotLevel level, long seed) {
        this.level = level;
        this.random = new Random(seed);
    }

    @Override
    public Play choose(BotContext context) {
        if (context.hand().isEmpty()) {
            return Play.pass();
        }
        if (context.lastPlay() == null || context.lastPlay().isPass()) {
            return lead(context.hand());
        }

        boolean teammatePlaying = context.seat() != context.landlordSeat()
                && context.lastPlaySeat() >= 0
                && context.lastPlaySeat() != context.landlordSeat()
                && context.lastPlaySeat() != context.seat();
        if (teammatePlaying) {
            return Play.pass();
        }

        if (level == BotLevel.EASY && random.nextDouble() < 0.30) {
            return Play.pass();
        }

        List<Play> candidates = PlayGenerator.beating(context.hand(), context.lastPlay());
        if (candidates.isEmpty()) {
            return Play.pass();
        }

        List<Play> nonBomb = new ArrayList<>(candidates.size());
        for (Play play : candidates) {
            if (!play.bomb()) {
                nonBomb.add(play);
            }
        }
        if (!nonBomb.isEmpty()) {
            return nonBomb.get(0);
        }

        boolean landlordAboutToWin = context.seat() != context.landlordSeat()
                && context.handSizes()[context.landlordSeat()] <= 2;
        boolean selfAboutToWin = context.hand().size() <= 3;
        return (landlordAboutToWin || selfAboutToWin) ? candidates.get(0) : Play.pass();
    }

    private Play lead(List<Card> hand) {
        SplitResult split = HandSplitter.split(hand);
        if (split.plays().isEmpty()) {
            return Play.pass();
        }
        List<Play> plays = new ArrayList<>(split.plays());
        plays.sort(Comparator
                .comparingInt((Play play) -> play.type() == PlayType.BOMB || play.type() == PlayType.ROCKET ? 1 : 0)
                .thenComparingInt(play -> -play.length())
                .thenComparingInt(Play::mainRank));
        return plays.get(0);
    }
}
