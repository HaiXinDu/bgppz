package com.wz.ddzz.hand;

import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HandStateTest {
    @Test
    void appliesConfiguredRules() {
        HandState hand = threeSeats(cards("H3"));
        hand.limitPayout(7);
        hand.bid(0, 3);
        hand.play(0, cards("S3", "H3"));
        assertThat(hand.settlement().deltas()).containsExactly(6, -3, -3);
    }


    private static List<Card> cards(String... codes) {
        return java.util.Arrays.stream(codes).map(Card::parse).toList();
    }

    private static HandState threeSeats(List<Card> bottom) {
        List<List<Card>> hands = List.of(
                new ArrayList<>(cards("S3")),
                new ArrayList<>(cards("S4", "H4")),
                new ArrayList<>(cards("S5", "H5", "C5"))
        );
        return new HandState(hands, bottom, 0, 1);
    }

    @Test
    @DisplayName("标准开局校验每家 17 张与底牌 3 张")
    void standardValidatesSizes() {
        List<List<Card>> bad = List.of(
                new ArrayList<>(cards("S3")),
                new ArrayList<>(cards("S4")),
                new ArrayList<>(cards("S5"))
        );
        assertThatThrownBy(() -> HandState.standard(bad, cards("JR", "JB", "S2"), 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("重复用牌直接拒绝构造")
    void rejectDuplicateCards() {
        List<List<Card>> hands = List.of(
                new ArrayList<>(cards("S3")),
                new ArrayList<>(cards("S3")),
                new ArrayList<>(cards("S5"))
        );
        assertThatThrownBy(() -> new HandState(hands, List.of(), 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("叫 3 分立即成为地主并拿到底牌")
    void bidThreeBecomesLandlord() {
        HandState state = threeSeats(cards("JR"));
        state.bid(0, 3);

        assertThat(state.status()).isEqualTo(HandStatus.PLAYING);
        assertThat(state.landlordSeat()).isZero();
        assertThat(state.handSizeOf(0)).isEqualTo(2);
        assertThat(state.handOf(0)).contains(Card.parse("JR"));
        assertThat(state.currentSeat()).isZero();
    }

    @Test
    @DisplayName("叫地主结束前不能查看底牌")
    void bottomCardsHiddenWhileBidding() {
        HandState state = threeSeats(cards("JR"));
        assertThatThrownBy(state::bottomCards).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("三家都不叫需要重新发牌")
    void allPassTriggersRedeal() {
        HandState state = threeSeats(cards("JR"));
        state.bid(0, 0);
        state.bid(1, 0);
        state.bid(2, 0);

        assertThat(state.status()).isEqualTo(HandStatus.REDEAL);
    }

    @Test
    @DisplayName("最高叫分者当地主")
    void highestBidWins() {
        HandState state = threeSeats(cards("JR"));
        state.bid(0, 1);
        state.bid(1, 2);
        state.bid(2, 0);

        assertThat(state.landlordSeat()).isEqualTo(1);
        assertThat(state.handSizeOf(1)).isEqualTo(3);
    }

    @Test
    @DisplayName("连续两家过牌后由最后出牌者先手")
    void twoPassesReturnLeadToLastPlayer() {
        HandState state = threeSeats(cards("JR"));
        state.bid(0, 3);
        state.play(0, cards("S3"));
        state.play(1, cards("S4"));
        state.play(2, cards("S5"));

        state.pass(0);
        state.pass(1);

        assertThat(state.lastPlay()).isNull();
        assertThat(state.currentSeat()).isEqualTo(2);
    }

    @Test
    @DisplayName("没轮到或没有的牌都会被拒绝")
    void rejectIllegalActions() {
        HandState state = threeSeats(cards("JR"));
        state.bid(0, 3);

        assertThatThrownBy(() -> state.play(1, cards("S4"))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> state.play(0, cards("D9"))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> state.pass(0)).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("炸弹计入倍数统计")
    void bombIsCounted() {
        List<List<Card>> hands = List.of(
                new ArrayList<>(cards("S9", "H9", "C9", "D9", "S3")),
                new ArrayList<>(cards("S4", "H4")),
                new ArrayList<>(cards("S5", "H5", "C5"))
        );
        HandState state = new HandState(hands, cards("JR"), 0, 1);
        state.bid(0, 3);
        state.play(0, cards("S9", "H9", "C9", "D9"));

        assertThat(state.bombCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("地主春天结算，三家分值之和为零")
    void settlementIsZeroSum() {
        List<List<Card>> hands = List.of(
                new ArrayList<>(cards("S3")),
                new ArrayList<>(cards("S4", "H4")),
                new ArrayList<>(cards("S5", "H5", "C5"))
        );
        HandState state = new HandState(hands, cards("H3"), 0, 1);
        state.bid(0, 3);
        state.play(0, cards("S3", "H3"));

        assertThat(state.status()).isEqualTo(HandStatus.SETTLE);
        Settlement settlement = state.settlement();
        assertThat(settlement.landlordWin()).isTrue();
        assertThat(settlement.multiplier()).isEqualTo(6);
        assertThat(settlement.deltaOf(0)).isEqualTo(12);
        assertThat(settlement.deltaOf(1)).isEqualTo(-6);
        assertThat(settlement.deltaOf(2)).isEqualTo(-6);
        assertThat(settlement.deltas().stream().mapToInt(Integer::intValue).sum()).isZero();
    }

    @Test
    @DisplayName("叫分倍数（1分 vs 3分）准确反映在结算分值上")
    void bidScoreMultipliesSettlement() {
        HandState bidOne = threeSeats(cards("H3"));
        bidOne.bid(0, 1);
        bidOne.bid(1, 0);
        bidOne.bid(2, 0);
        bidOne.play(0, cards("S3", "H3"));

        HandState bidThree = threeSeats(cards("H3"));
        bidThree.bid(0, 3);
        bidThree.play(0, cards("S3", "H3"));

        assertThat(bidOne.settlement().multiplier()).isEqualTo(2);
        assertThat(bidThree.settlement().multiplier()).isEqualTo(6);
        assertThat(bidThree.settlement().deltaOf(0)).isEqualTo(bidOne.settlement().deltaOf(0) * 3);
    }
}
