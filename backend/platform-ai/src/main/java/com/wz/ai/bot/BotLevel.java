package com.wz.ai.bot;

public enum BotLevel {

    /** 随机性较大，用于新手引导。 */
    EASY,
    /** 最小代价压牌，用于断线托管。 */
    NORMAL,
    /** 残局穷举，用于练习对手。 */
    HARD
}
