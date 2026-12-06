package com.wz.ddzz.play;

import com.wz.ddzz.card.Card;

import java.util.List;

/**
 * 一次出牌。mainRank 是比较大小用的主点数：顺子连对取最大点，飞机取最大的三张点。
 */
public record Play(PlayType type, int mainRank, int length, List<Card> cards) {

    public Play {
        cards = List.copyOf(cards);
    }

    public static Play pass() {
        return new Play(PlayType.PASS, 0, 0, List.of());
    }

    public boolean isPass() {
        return type == PlayType.PASS;
    }

    public boolean bomb() {
        return type.bomb();
    }
}
