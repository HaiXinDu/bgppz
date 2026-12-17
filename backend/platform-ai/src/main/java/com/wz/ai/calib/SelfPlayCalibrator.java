package com.wz.ai.calib;

import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.BotStrategy;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ai.feature.HandFeatureExtractor;
import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;
import com.wz.ai.winrate.WinRateTable;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.play.Play;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 自对弈标定：批量跑 AI 对局，统计「手牌特征 → 胜率」，产出分桶查表。
 * 用法：SelfPlayCalibrator [局数] [输出路径]
 */
public final class SelfPlayCalibrator {

    private static final int MAX_STEPS = 400;

    private SelfPlayCalibrator() {
    }

    public static WinRateTable run(int hands, long seed) {
        WinRateTable table = WinRateTable.empty();
        for (int index = 0; index < hands; index++) {
            playOne(table, seed + index);
        }
        return table;
    }

    private static void playOne(WinRateTable table, long seed) {
        List<Card> deck = new ArrayList<>(Deck.full());
        Collections.shuffle(deck, new Random(seed));

        List<List<Card>> hands = List.of(
                new ArrayList<>(deck.subList(0, 17)),
                new ArrayList<>(deck.subList(17, 34)),
                new ArrayList<>(deck.subList(34, 51))
        );
        List<Card> bottom = new ArrayList<>(deck.subList(51, 54));

        int landlordSeat = (int) Math.floorMod(seed, 3);
        HandState state = new HandState(hands, bottom, landlordSeat, 1);
        state.bid(landlordSeat, 3);

        HandFeatures[] features = new HandFeatures[3];
        for (int seat = 0; seat < 3; seat++) {
            features[seat] = HandFeatureExtractor.extract(state.handOf(seat));
        }

        BotStrategy strategy = new RuleBotStrategy(BotLevel.NORMAL, seed * 31 + 7);
        int steps = 0;
        while (state.status() == HandStatus.PLAYING && steps++ < MAX_STEPS) {
            int seat = state.currentSeat();
            int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
            Play choice = strategy.choose(new BotContext(
                    seat, state.handOf(seat), state.lastPlay(), state.lastPlaySeat(),
                    state.landlordSeat(), sizes, state.playedRankCounts()));
            if (choice.isPass()) {
                state.pass(seat);
            } else {
                state.play(seat, choice.cards());
            }
        }

        if (state.status() != HandStatus.SETTLE) {
            return;
        }
        boolean landlordWin = state.settlement().landlordWin();
        for (int seat = 0; seat < 3; seat++) {
            boolean isLandlord = seat == landlordSeat;
            boolean win = isLandlord == landlordWin;
            table.record(isLandlord ? HandRole.LANDLORD : HandRole.FARMER, features[seat], win);
        }
    }

    public static void main(String[] args) throws IOException {
        int hands = args.length > 0 ? Integer.parseInt(args[0]) : 2000;
        Path output = Path.of(args.length > 1 ? args[1] : "winrate-table.csv");

        long start = System.currentTimeMillis();
        WinRateTable table = run(hands, 20260101L);
        table.save(output);
        long cost = System.currentTimeMillis() - start;

        System.out.printf("hands=%d buckets=%d samples=%d cost=%dms output=%s%n",
                hands, table.bucketCount(), table.sampleCount(), cost, output.toAbsolutePath());
    }
}
