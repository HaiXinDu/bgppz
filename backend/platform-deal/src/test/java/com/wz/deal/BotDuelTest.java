package com.wz.deal;

import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;
import com.wz.ddzz.hand.GameMode;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.play.Play;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 同一牌序轮换难度和身份。胜率只用于观察，回归检查不依赖随机胜率阈值。 */
class BotDuelTest {
    @ParameterizedTest
    @EnumSource(GameMode.class)
    void pairedGamesFinishWithPublicCardCounts(GameMode mode) {
        int deals = Integer.getInteger("ai.duel.deals", 30);
        int hardLandlordWins = 0;
        int hardFarmerWins = 0;
        for (int i = 0; i < deals; i++) {
            long seed = 20261217L + i;
            List<Card> deck = ShuffleDealer.shuffle(ByteBuffer.allocate(32).putLong(seed).array(), mode);
            if (landlordWins(deck, seed, BotLevel.HARD, BotLevel.NORMAL)) {
                hardLandlordWins++;
            }
            if (!landlordWins(deck, seed, BotLevel.NORMAL, BotLevel.HARD)) {
                hardFarmerWins++;
            }
        }
        System.out.printf("%s paired deals=%d hard landlord wins=%d hard farmer wins=%d%n",
                mode, deals, hardLandlordWins, hardFarmerWins);
    }

    private static boolean landlordWins(List<Card> deck, long seed, BotLevel landlord, BotLevel farmer) {
        var state = HandState.standard(List.of(deck.subList(0, 17), deck.subList(17, 34),
                deck.subList(34, 51)), deck.subList(51, Deck.SIZE), 0, 1);
        state.bid(0, 3);
        var bots = List.of(new RuleBotStrategy(landlord, seed), new RuleBotStrategy(farmer, seed),
                new RuleBotStrategy(farmer, seed));
        // 两次不出后必须有人出牌，至多消耗 3 × 54 个回合。
        for (int turn = 0; state.status() == HandStatus.PLAYING && turn < 3 * Deck.SIZE; turn++) {
            int seat = state.currentSeat();
            int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
            int[] played = state.playedRankCounts();
            assertThat(Arrays.stream(played).sum() + Arrays.stream(sizes).sum()).isEqualTo(Deck.SIZE);
            Play move = bots.get(seat).choose(new BotContext(seat, state.handOf(seat),
                    state.lastPlay(), state.lastPlaySeat(), state.landlordSeat(), sizes, played));
            if (move.isPass()) {
                state.pass(seat);
            } else {
                state.play(seat, move.cards());
            }
        }
        assertThat(state.status()).as("seed %d", seed).isEqualTo(HandStatus.SETTLE);
        assertThat(state.settlement().deltas().stream().mapToInt(Integer::intValue).sum()).isZero();
        return state.settlement().landlordWin();
    }
}
