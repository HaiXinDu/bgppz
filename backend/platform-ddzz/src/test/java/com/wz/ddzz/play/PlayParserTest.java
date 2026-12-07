package com.wz.ddzz.play;

import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlayParserTest {

    @Test
    @DisplayName("基础牌型：单、对、三、炸弹、火箭")
    void basicTypes() {
        assertThat(PlayParser.parse("S3").type()).isEqualTo(PlayType.SINGLE);
        assertThat(PlayParser.parse("S3", "H3").type()).isEqualTo(PlayType.PAIR);
        assertThat(PlayParser.parse("S3", "H3", "C3").type()).isEqualTo(PlayType.TRIPLE);
        assertThat(PlayParser.parse("S3", "H3", "C3", "D3").type()).isEqualTo(PlayType.BOMB);
        assertThat(PlayParser.parse("JB", "JR").type()).isEqualTo(PlayType.ROCKET);
    }

    @Test
    @DisplayName("三带一与三带二，主点数取三张的点")
    void tripleWithKickers() {
        Play withSingle = PlayParser.parse("S3", "H3", "C3", "S5");
        assertThat(withSingle.type()).isEqualTo(PlayType.TRIPLE_WITH_SINGLE);
        assertThat(withSingle.mainRank()).isEqualTo(3);

        Play withPair = PlayParser.parse("S3", "H3", "C3", "S5", "H5");
        assertThat(withPair.type()).isEqualTo(PlayType.TRIPLE_WITH_PAIR);
        assertThat(withPair.mainRank()).isEqualTo(3);
    }

    @Test
    @DisplayName("顺子至少 5 张且连续，不能含 2 与大小王")
    void straights() {
        Play straight = PlayParser.parse("S3", "H4", "C5", "D6", "S7");
        assertThat(straight.type()).isEqualTo(PlayType.STRAIGHT);
        assertThat(straight.mainRank()).isEqualTo(7);

        Play aceHigh = PlayParser.parse("S10", "HJ", "CQ", "DK", "SA");
        assertThat(aceHigh.mainRank()).isEqualTo(Card.RANK_ACE);

        assertThatThrownBy(() -> PlayParser.parse("S3", "H4", "C5", "D6"))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> PlayParser.parse("S3", "H4", "C5", "D6", "S8"))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> PlayParser.parse("SJ", "HQ", "CK", "DA", "S2"))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("连对至少 3 对且连续")
    void consecutivePairs() {
        Play chain = PlayParser.parse("S3", "H3", "S4", "H4", "S5", "H5");
        assertThat(chain.type()).isEqualTo(PlayType.CONSECUTIVE_PAIRS);
        assertThat(chain.mainRank()).isEqualTo(5);

        assertThatThrownBy(() -> PlayParser.parse("S3", "H3", "S4", "H4"))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> PlayParser.parse("S3", "H3", "S4", "H4", "S6", "H6"))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("飞机三种形态")
    void planes() {
        Play pure = PlayParser.parse("S3", "H3", "C3", "S4", "H4", "C4");
        assertThat(pure.type()).isEqualTo(PlayType.PLANE);
        assertThat(pure.mainRank()).isEqualTo(4);

        Play withSingles = PlayParser.parse("S3", "H3", "C3", "S4", "H4", "C4", "S5", "H6");
        assertThat(withSingles.type()).isEqualTo(PlayType.PLANE_WITH_SINGLES);

        Play withPairs = PlayParser.parse("S3", "H3", "C3", "S4", "H4", "C4", "S5", "H5", "S6", "H6");
        assertThat(withPairs.type()).isEqualTo(PlayType.PLANE_WITH_PAIRS);
    }

    @Test
    @DisplayName("四带二：带两张单或两对")
    void fourWithKickers() {
        Play twoSingles = PlayParser.parse("S3", "H3", "C3", "D3", "S5", "H6");
        assertThat(twoSingles.type()).isEqualTo(PlayType.FOUR_WITH_TWO_SINGLES);
        assertThat(twoSingles.mainRank()).isEqualTo(3);

        Play twoPairs = PlayParser.parse("S3", "H3", "C3", "D3", "S5", "H5", "S6", "H6");
        assertThat(twoPairs.type()).isEqualTo(PlayType.FOUR_WITH_TWO_PAIRS);
    }

    @Test
    @DisplayName("两个炸弹一起出不是合法牌型")
    void twoBombsRejected() {
        assertThatThrownBy(() ->
                PlayParser.parse("S3", "H3", "C3", "D3", "S4", "H4", "C4", "D4"))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("空出牌直接拒绝")
    void emptyRejected() {
        assertThatThrownBy(() -> PlayParser.parse(new java.util.ArrayList<com.wz.ddzz.card.Card>()))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("重复牌与包含 null 的出牌直接拒绝")
    void duplicateAndNullRejected() {
        assertThatThrownBy(() -> PlayParser.parse("JB", "JB")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> PlayParser.parse("S3", "S3", "S3", "S3")).isInstanceOf(BizException.class);
        java.util.List<Card> withNull = new java.util.ArrayList<>();
        withNull.add(Card.parse("S3"));
        withNull.add(null);
        assertThatThrownBy(() -> PlayParser.parse(withNull)).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("多连三张配翅膀时优先取最大主点数飞机")
    void planePrefersHighestMainRank() {
        Play plane = PlayParser.parse(
                "S3", "H3", "C3",
                "S4", "H4", "C4",
                "S5", "H5", "C5",
                "S6", "H6", "C6",
                "S7", "H7", "C7",
                "S8");
        assertThat(plane.type()).isEqualTo(PlayType.PLANE_WITH_SINGLES);
        assertThat(plane.mainRank()).isEqualTo(7);
    }
}
