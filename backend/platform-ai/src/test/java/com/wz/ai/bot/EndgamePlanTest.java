package com.wz.ai.bot;

import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.common.bot.BotStyle;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayRules;
import com.wz.ddzz.play.PlayType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EndgamePlanTest {
    private static List<Card> cards(String codes) {
        return Arrays.stream(codes.split(" ")).map(Card::parse).toList();
    }

    private static Play play(String codes) {
        return PlayParser.parse(cards(codes));
    }

    @Test
    void everyLevelTakesImmediateWinIncludingWingsAndFourWithTwo() {
        for (String codes : List.of("S4 H4 C4 D4 S6 S8", "S4 H4 C4 D4 S6 H6 S8 H8",
                "S5 H5 C5 S6 H6 C6 S9 H9", "S5 H5 C5 S6 H6 C6 SA HA S2 H2",
                "S5 H5 C5 S6 H6 C6 JB JR")) {
            Play win = play(codes);
            assertThat(HandSplitter.splitForPlay(win.cards()).plays()).containsExactly(win);
            for (BotLevel level : BotLevel.values()) {
                Play chosen = new RuleBotStrategy(level, 1).choose(new BotContext(
                        0, win.cards(), null, -1, 0, new int[]{win.length(), 1, 2}));
                assertThat(chosen).isEqualTo(win);
            }
        }
    }

    @Test
    void styleAffectsCloseBidsAndControlCostButNeverOverridesAnImmediateWin() {
        BotStrategy safe = new RuleBotStrategy(BotLevel.NORMAL, 1, BotStyle.CONSERVATIVE);
        BotStrategy balanced = new RuleBotStrategy(BotLevel.NORMAL, 1);
        BotStrategy bold = new RuleBotStrategy(BotLevel.NORMAL, 1, BotStyle.BOLD);
        int closeBids = 0;
        for (int seed = 0; seed < 60; seed++) {
            List<Card> deck = new ArrayList<>(Deck.full());
            Collections.shuffle(deck, new Random(seed));
            List<Card> hand = deck.subList(0, 17);
            int low = safe.chooseBid(hand, 0, 0);
            int high = bold.chooseBid(hand, 0, 0);
            assertThat(balanced.chooseBid(hand, 0, 0)).isBetween(low, high);
            if (low < high) {
                closeBids++;
            }
        }
        assertThat(closeBids).isPositive();
        var early = new BotContext(1, cards("S3 H5 C6 D7 S9 S2"), play("S10"), 0, 0, new int[]{12, 6, 10});
        assertThat(safe.choose(early).isPass()).isTrue();
        assertThat(bold.choose(early)).isEqualTo(play("S2"));
        var finish = new BotContext(1, cards("S2"), play("S10"), 0, 0, new int[]{12, 1, 10});
        assertThat(safe.choose(finish)).isEqualTo(play("S2"));
        assertThat(bold.choose(finish)).isEqualTo(play("S2"));
    }

    @Test
    void letsNextFarmerFinishOnSmallLeadUnlessLandlordAlsoHasOneLeft() {
        List<Card> hand = cards("S5 H6 CQ S2");
        Play small = play("C4");
        for (BotLevel level : List.of(BotLevel.NORMAL, BotLevel.HARD)) {
            var bot = new RuleBotStrategy(level, 7);
            assertThat(bot.choose(new BotContext(1, hand, small, 0, 0, new int[]{7, 4, 1})).isPass()).isTrue();
            assertThat(bot.choose(new BotContext(1, hand, small, 0, 0, new int[]{1, 4, 1}))).isEqualTo(play("S2"));
        }
    }

    @Test
    void normalPreservesLowPairsAndTriplesWithoutSpendingControlCards() {
        var bot = new RuleBotStrategy(BotLevel.NORMAL, 1);
        assertThat(bot.choose(new BotContext(0, cards("S4 H4 S7 SJ"), play("C3"), 2, 0,
                new int[]{4, 6, 7}))).isEqualTo(play("S7"));
        assertThat(bot.choose(new BotContext(0, cards("S4 H4 C4 S7 H7"), play("C3 H3"), 2, 0,
                new int[]{5, 6, 7}))).isEqualTo(play("H7 S7"));
        assertThat(bot.choose(new BotContext(0, cards("SK HK S2"), play("CQ"), 2, 0,
                new int[]{3, 6, 7})).mainRank()).isEqualTo(Card.RANK_KING);
    }

    @Test
    void hardUsesAlternativeKickerToSaveStraight() {
        List<Card> hand = cards("S8 H8 C8 S3 H4 C5 D6 H7 SJ");
        Play last = play("S6 H6 C6 H3");
        BotContext ctx = new BotContext(1, hand, last, 0, 0, new int[]{8, 9, 6});
        Play chosen = new RuleBotStrategy(BotLevel.HARD, 1).choose(ctx);
        assertThat(chosen).isEqualTo(play("S8 H8 C8 SJ"));
        assertThat(new EndgamePlan(hand).after(chosen)).isOne();
    }

    @Test
    void farmersCoverPairsBeforeLandlordButLetPartnerLeadAfterLandlordPasses() {
        for (BotLevel level : List.of(BotLevel.NORMAL, BotLevel.HARD)) {
            BotStrategy bot = new RuleBotStrategy(level, 22);
            List<Card> hand = cards("S6 H6 SQ HQ S9");
            Play last = play("S4 H4");
            assertThat(bot.choose(new BotContext(1, hand, last, 0, 2, new int[]{6, 5, 2})))
                    .isEqualTo(play("SQ HQ"));
            assertThat(bot.choose(new BotContext(1, hand, last, 2, 0, new int[]{2, 5, 6})).isPass()).isTrue();
            assertThat(bot.choose(new BotContext(1, cards("JB JR S3 H3"),
                    last, 2, 0, new int[]{2, 4, 1})).isPass()).isTrue();
        }
    }

    @Test
    void blockWithIntactBombAndDoNotBreakItForCheapTricks() {
        List<Card> hand = cards("S9 H9 D9 C9 S3 S5 S7");
        for (BotLevel level : List.of(BotLevel.NORMAL, BotLevel.HARD)) {
            BotStrategy bot = new RuleBotStrategy(level, 2);
            Play last = play("S8");
            assertThat(bot.choose(new BotContext(1, hand, last, 0, 2, new int[]{4, 7, 1})).type())
                    .isEqualTo(PlayType.BOMB);
            assertThat(bot.choose(new BotContext(1, hand, last, 0, 0, new int[]{10, 7, 9})).isPass()).isTrue();
        }
    }

    @Test
    void cannotFeedEitherFarmerWhenOneHasOneCardAndTheOtherHasTwo() {
        for (BotLevel level : List.of(BotLevel.NORMAL, BotLevel.HARD)) {
            var ctx = new BotContext(0, cards("S4 S6 H6 S8 H8 C8 S9"), null, -1, 0, new int[]{7, 1, 2});
            assertThat(new RuleBotStrategy(level, 4).choose(ctx).length()).isGreaterThan(2);
        }
    }

    @Test
    void generatorAndMinimumMatchIndependentPhysicalCardEnumeration() {
        for (String codes : List.of("S3 H3 C3 D3 S4 H4 C4 S5 H5 C5 JB JR",
                "S7 H7 C7 D7 SA HA S2 H2 S5 H5", "S4 H4 S5 H5 S6 H6 S7 S8 S9 S10",
                "S7 H7 C7 S8 H8 C8 S9 H9 S10 H10 SJ CJ", "S4 H4 C4 S5 H5 C5 S6 H6 C6 S7 C7 H7")) {
            List<Card> hand = cards(codes);
            EndgamePlan plan = new EndgamePlan(hand);
            int n = 1 << hand.size();
            int[] turns = new int[n];
            Set<Play> legal = new HashSet<>();
            for (int mask = 1; mask < n; mask++) {
                List<Card> subset = new ArrayList<>();
                for (int i = 0; i < hand.size(); i++) {
                    if ((mask & (1 << i)) != 0) {
                        subset.add(hand.get(i));
                    }
                }
                Play parsed = PlayParser.match(subset);
                if (parsed != null) {
                    legal.add(parsed);
                    turns[mask] = 1;
                } else {
                    turns[mask] = hand.size();
                    for (int part = (mask - 1) & mask; part > 0; part = (part - 1) & mask) {
                        turns[mask] = Math.min(turns[mask], turns[part] + turns[mask ^ part]);
                    }
                }
            }
            assertThat(plan.rounds()).as(codes).isEqualTo(turns[n - 1]);
            assertThat(ranks(plan.choices())).isEqualTo(ranks(legal));
            assertThat(plan.choices()).hasSize(ranks(legal).size());
            for (Play choice : plan.choices()) {
                int rest = n - 1;
                for (Card card : choice.cards()) {
                    rest ^= 1 << hand.indexOf(card);
                }
                assertThat(plan.after(choice)).as(choice.toString()).isEqualTo(turns[rest]);
            }
            for (String last : List.of("S3", "S3 H3", "S3 H3 C3", "S3 H3 C3 S5", "S3 H3 C3 S5 H5",
                    "S3 S4 S5 S6 S7", "S3 H3 S4 H4 S5 H5", "S3 H3 C3 S4 H4 C4",
                    "S3 H3 C3 S4 H4 C4 S6 S7", "S3 H3 C3 S4 H4 C4 S6 H6 S7 H7",
                    "S3 H3 D3 C3 S5 S6", "S3 H3 D3 C3 S5 H5 S6 H6", "S3 H3 C3 D3", "JB JR")) {
                Play target = play(last);
                List<Play> expected = legal.stream().filter(p -> PlayRules.canBeat(p, target)).toList();
                assertThat(ranks(PlayGenerator.beating(hand, target))).as(codes + " vs " + last)
                        .isEqualTo(ranks(expected));
            }
        }
    }

    private static Set<List<Integer>> ranks(Iterable<Play> plays) {
        Set<List<Integer>> result = new HashSet<>();
        for (Play play : plays) {
            result.add(play.cards().stream().map(Card::rank).toList());
        }
        return result;
    }
}
