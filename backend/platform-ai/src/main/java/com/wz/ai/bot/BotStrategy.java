package com.wz.ai.bot;

import com.wz.common.bot.BotStyle;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.GameMode;
import com.wz.ddzz.play.Play;

import java.util.List;

public interface BotStrategy {

    Play choose(BotContext context);

    default int chooseBid(List<Card> hand, int highestBid, int bidsMade) {
        return 0;
    }

    default int chooseBid(List<Card> hand, int highestBid, int bidsMade, GameMode mode, BotStyle style) {
        return chooseBid(hand, highestBid, bidsMade);
    }
}
