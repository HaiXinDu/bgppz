package com.wz.ddzz.card;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardTest {

    @Test
    @DisplayName("编码解析与还原保持一致")
    void codeRoundTrip() {
        assertThat(Card.parse("S10").code()).isEqualTo("S10");
        assertThat(Card.parse("HA").code()).isEqualTo("HA");
        assertThat(Card.parse("D2").code()).isEqualTo("D2");
        assertThat(Card.parse("JB").code()).isEqualTo("JB");
        assertThat(Card.parse("JR").code()).isEqualTo("JR");
    }

    @Test
    @DisplayName("黑桃 J 不能与小王的编码混淆")
    void spadeJackIsNotJoker() {
        Card spadeJack = Card.parse("SJ");
        assertThat(spadeJack.rank()).isEqualTo(Card.RANK_JACK);
        assertThat(spadeJack.joker()).isFalse();

        Card smallJoker = Card.parse("JB");
        assertThat(smallJoker.rank()).isEqualTo(Card.RANK_SMALL_JOKER);
        assertThat(smallJoker.joker()).isTrue();
    }

    @Test
    @DisplayName("点数大小：2 大于 A，大王最大")
    void rankOrdering() {
        assertThat(Card.parse("S2").rank()).isEqualTo(Card.RANK_TWO);
        assertThat(Card.parse("S2").compareTo(Card.parse("SA"))).isPositive();
        assertThat(Card.parse("JR").compareTo(Card.parse("JB"))).isPositive();
    }

    @Test
    @DisplayName("非法编码与非法点数直接拒绝")
    void rejectIllegal() {
        assertThatThrownBy(() -> Card.parse("S1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Card.parse("S11")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Card.parse("S")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Card.parse("X5")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Card.parse("J3")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Card.parse("S03")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Card.parse("S+3")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Card(Card.RANK_BIG_JOKER, 'S'))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Card(Card.CHAIN_MIN_RANK, 'X'))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
