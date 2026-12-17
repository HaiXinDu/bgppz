package com.wz.ai.bot;

import com.wz.common.bot.BotStyle;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.GameMode;
import com.wz.ddzz.play.Play;

import java.util.List;

/**
 * 出牌决策上下文。handSizes 是三家当前手牌数，用于判断是否需要抢牌或让牌；
 * playedRankCounts 是场上已经打出的各点数张数，供困难难度记牌；
 * gameMode 与 style 用于适配经典/不洗牌节奏及不同人设风格。
 */
public record BotContext(int seat, List<Card> hand, Play lastPlay,
                         int lastPlaySeat, int landlordSeat, int[] handSizes,
                         int[] playedRankCounts, GameMode gameMode, BotStyle style) {

    public BotContext {
        playedRankCounts = playedRankCounts == null
                ? new int[Card.RANK_BIG_JOKER + 1]
                : playedRankCounts;
        gameMode = gameMode == null ? GameMode.CLASSIC : gameMode;
        style = style == null ? BotStyle.NORMAL : style;
    }

    public BotContext(int seat, List<Card> hand, Play lastPlay, int lastPlaySeat,
                      int landlordSeat, int[] handSizes) {
        this(seat, hand, lastPlay, lastPlaySeat, landlordSeat, handSizes,
                new int[Card.RANK_BIG_JOKER + 1], GameMode.CLASSIC, BotStyle.NORMAL);
    }

    public BotContext(int seat, List<Card> hand, Play lastPlay, int lastPlaySeat,
                      int landlordSeat, int[] handSizes, int[] playedRankCounts) {
        this(seat, hand, lastPlay, lastPlaySeat, landlordSeat, handSizes,
                playedRankCounts, GameMode.CLASSIC, BotStyle.NORMAL);
    }
}
