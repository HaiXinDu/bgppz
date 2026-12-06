package com.wz.ddzz.play;

/**
 * 斗地主全部合法牌型。
 */
public enum PlayType {

    SINGLE(1),
    PAIR(2),
    TRIPLE(3),
    TRIPLE_WITH_SINGLE(4),
    TRIPLE_WITH_PAIR(5),
    STRAIGHT(0),
    CONSECUTIVE_PAIRS(0),
    PLANE(0),
    PLANE_WITH_SINGLES(0),
    PLANE_WITH_PAIRS(0),
    FOUR_WITH_TWO_SINGLES(6),
    FOUR_WITH_TWO_PAIRS(8),
    BOMB(4),
    ROCKET(2),
    PASS(0);

    private final int fixedSize;

    PlayType(int fixedSize) {
        this.fixedSize = fixedSize;
    }

    /**
     * 固定张数的牌型返回张数，长度可变的牌型（顺子、连对、飞机）返回 0。
     */
    public int fixedSize() {
        return fixedSize;
    }

    public boolean bomb() {
        return this == BOMB || this == ROCKET;
    }
}
