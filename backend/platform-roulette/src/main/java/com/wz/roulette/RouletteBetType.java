package com.wz.roulette;

/**
 * 欧式轮盘下注区域与固定赔率（含本金）。
 */
public enum RouletteBetType {

    RED("红", 2),
    BLACK("黑", 2),
    ODD("单", 2),
    EVEN("双", 2),
    LOW("小 1-18", 2),
    HIGH("大 19-36", 2),
    DOZEN_1("第一打 1-12", 3),
    DOZEN_2("第二打 13-24", 3),
    DOZEN_3("第三打 25-36", 3),
    STRAIGHT("单号", 36);

    private final String label;
    private final int multiplier;

    RouletteBetType(String label, int multiplier) {
        this.label = label;
        this.multiplier = multiplier;
    }

    public String label() {
        return label;
    }

    public int multiplier() {
        return multiplier;
    }
}
