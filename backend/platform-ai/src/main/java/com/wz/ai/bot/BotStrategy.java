package com.wz.ai.bot;

import com.wz.ddzz.play.Play;

public interface BotStrategy {

    Play choose(BotContext context);
}
