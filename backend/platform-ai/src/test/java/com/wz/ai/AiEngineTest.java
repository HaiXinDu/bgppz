package com.wz.ai;

import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.BotStrategy;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ai.calib.SelfPlayCalibrator;
import com.wz.ai.feature.HandFeatureExtractor;
import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;
import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.ai.winrate.WinRateTable;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class AiEngineTest {

    private static List<Card> sampleHand(long seed) {
        List<Card> deck = new ArrayList<>(Deck.full());
        Collections.shuffle(deck, new Random(seed));
        return new ArrayList<>(deck.subList(0, 17));
    }

    @Test
    @DisplayName("拆牌不丢牌，每种牌型都合法")
    void splitConsumesAllCards() {
        for (long seed = 1; seed <= 20; seed++) {
            List<Card> hand = sampleHand(seed);
            SplitResult split = HandSplitter.split(hand);
            int total = split.plays().stream().mapToInt(play -> play.length()).sum();
            assertThat(total).isEqualTo(hand.size());
            assertThat(split.rounds()).isPositive();
        }
    }

    @Test
    @DisplayName("候选出牌必须真的能压过上家")
    void generatedPlaysAlwaysBeat() {
        List<Card> hand = sampleHand(42);
        List<Play> all = List.of(
                PlayParser.parse("S3"),
                PlayParser.parse("S3", "H3"),
                PlayParser.parse("S3", "H3", "C3"),
                PlayParser.parse("S3", "H4", "C5", "D6", "S7")
        );
        for (Play last : all) {
            for (Play candidate : PlayGenerator.beating(hand, last)) {
                assertThat(PlayRules.canBeat(candidate, last)).isTrue();
            }
        }
    }

    @Test
    @DisplayName("三档 AI 对局能正常结束并结算")
    void selfPlayAlwaysSettles() {
        for (long seed = 1; seed <= 40; seed++) {
            List<Card> deck = new ArrayList<>(Deck.full());
            Collections.shuffle(deck, new Random(seed));
            List<List<Card>> hands = List.of(
                    new ArrayList<>(deck.subList(0, 17)),
                    new ArrayList<>(deck.subList(17, 34)),
                    new ArrayList<>(deck.subList(34, 51))
            );
            List<Card> bottom = new ArrayList<>(deck.subList(51, 54));
            int landlordSeat = (int) (seed % 3);

            HandState state = new HandState(hands, bottom, landlordSeat, 1);
            state.bid(landlordSeat, 3);
            BotStrategy strategy = new RuleBotStrategy(BotLevel.NORMAL, seed);

            int steps = 0;
            while (state.status() == HandStatus.PLAYING && steps++ < 400) {
                int seat = state.currentSeat();
                int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
                Play choice = strategy.choose(new BotContext(
                        seat, state.handOf(seat), state.lastPlay(), state.lastPlaySeat(),
                        state.landlordSeat(), sizes));
                if (choice.isPass()) {
                    state.pass(seat);
                } else {
                    state.play(seat, choice.cards());
                }
            }

            assertThat(state.status()).isEqualTo(HandStatus.SETTLE);
            assertThat(state.settlement().deltas().stream().mapToInt(Integer::intValue).sum()).isZero();
        }
    }

    @Test
    @DisplayName("胜率表记录、平滑与落盘往返一致")
    void winRateTableRoundTrip() throws IOException {
        WinRateTable table = WinRateTable.empty();
        HandFeatures features = new HandFeatures(1, 2, 1, 9);
        table.record(HandRole.LANDLORD, features, true);
        table.record(HandRole.LANDLORD, features, true);
        table.record(HandRole.LANDLORD, features, false);

        double smoothed = table.lookup(features, HandRole.LANDLORD);
        assertThat(smoothed).isBetween(0.5, 0.85);

        Path file = Files.createTempFile("winrate", ".csv");
        table.save(file);
        WinRateTable loaded = WinRateTable.load(file);
        assertThat(loaded.bucketCount()).isEqualTo(1);
        assertThat(loaded.lookup(features, HandRole.LANDLORD)).isCloseTo(smoothed, org.assertj.core.data.Offset.offset(1e-9));
        Files.deleteIfExists(file);
    }

    @Test
    @DisplayName("缺少样本的桶走启发式兜底")
    void unknownBucketFallsBack() {
        WinRateTable table = WinRateTable.empty();
        HandFeatures strong = new HandFeatures(2, 4, 3, 6);
        HandFeatures weak = new HandFeatures(0, 0, 0, 14);

        assertThat(table.lookup(strong, HandRole.LANDLORD))
                .isGreaterThan(table.lookup(weak, HandRole.LANDLORD));
    }

    @Test
    @DisplayName("自对弈标定能产出非空查表")
    void calibratorProducesTable() {
        WinRateTable table = SelfPlayCalibrator.run(40, 20260101L);
        assertThat(table.bucketCount()).isPositive();
        assertThat(table.sampleCount()).isPositive();
    }

    @Test
    @DisplayName("特征提取与拆牌轮次一致")
    void featuresMatchSplit() {
        List<Card> hand = sampleHand(7);
        HandFeatures features = HandFeatureExtractor.extract(hand);
        assertThat(features.rounds()).isEqualTo(HandSplitter.split(hand).rounds());
    }
}
