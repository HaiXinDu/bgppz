package com.wz.ai.bot;

import com.wz.ddzz.play.Play;

/**
 * 出牌决策上下文。handSizes 是三家当前手牌数，用于判断是否需要抢牌或让牌。
 */
public record BotContext(int seat, java.util.List<com.wz.ddzz.card.Card> hand, Play lastPlay,
                         int lastPlaySeat, int landlordSeat, int[] handSizes) {
}
