package com.wz.lottery;

/**
 * 幸运双色球固定赔率奖项等级。
 */
public enum LotteryPrizeTier {

    FIRST(1, "一等奖", "6红 + 1蓝", 10000),
    SECOND(2, "二等奖", "6红 + 0蓝", 2000),
    THIRD(3, "三等奖", "5红 + 1蓝", 300),
    FOURTH(4, "四等奖", "5红 或 4红+1蓝", 20),
    FIFTH(5, "五等奖", "4红 或 3红+1蓝", 5),
    SIXTH(6, "六等奖", "命中蓝球", 2);

    private final int level;
    private final String label;
    private final String rule;
    private final int multiplier;

    LotteryPrizeTier(int level, String label, String rule, int multiplier) {
        this.level = level;
        this.label = label;
        this.rule = rule;
        this.multiplier = multiplier;
    }

    public int level() {
        return level;
    }

    public String label() {
        return label;
    }

    public String rule() {
        return rule;
    }

    public int multiplier() {
        return multiplier;
    }

    public static String labelOf(int level) {
        for (LotteryPrizeTier tier : values()) {
            if (tier.level == level) {
                return tier.label;
            }
        }
        return "未中奖";
    }
}
