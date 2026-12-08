package com.wz.ai.bot;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;

import java.util.List;

/**
 * 出牌决策上下文。handSizes 是三家当前手牌数，用于判断是否需要抢牌或让牌；
 * playedRankCounts 是场上已经打出的各点数张数，供困难难度记牌。
 */
public record BotContext(int seat, List<Card> hand, Play lastPlay,
                         int lastPlaySeat, int landlordSeat, int[] handSizes,
                         int[] playedRankCounts) {

    public BotContext(int seat, List<Card> hand, Play lastPlay, int lastPlaySeat,
                      int landlordSeat, int[] handSizes) {
        this(seat, hand, lastPlay, lastPlaySeat, landlordSeat, handSizes,
                new int[Card.RANK_BIG_JOKER + 1]);
    }
}
