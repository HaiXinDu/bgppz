package com.wz.slot;

/**
 * 幸运老虎机滚轮符号、权重与单线赔率定义。
 * 总权重 100，理论返奖率（RTP）约 95.63%。
 */
public enum SlotSymbol {

    CHERRY("樱桃", "🍒", 32, 5, 2),
    LEMON("柠檬", "🍋", 26, 10, 0),
    BELL("金铃", "🔔", 18, 20, 0),
    CLOVER("四叶草", "🍀", 12, 45, 0),
    DIAMOND("蓝钻", "💎", 7, 100, 0),
    SEVEN("幸运7", "7️⃣", 3, 250, 0),
    WILD("百搭王冠", "👑", 2, 500, 0);

    private final String label;
    private final String icon;
    private final int weight;
    private final int payout3;
    private final int payout2;

    SlotSymbol(String label, String icon, int weight, int payout3, int payout2) {
        this.label = label;
        this.icon = icon;
        this.weight = weight;
        this.payout3 = payout3;
        this.payout2 = payout2;
    }

    public String label() {
        return label;
    }

    public String icon() {
        return icon;
    }

    public int weight() {
        return weight;
    }

    public int payout3() {
        return payout3;
    }

    public int payout2() {
        return payout2;
    }
}
