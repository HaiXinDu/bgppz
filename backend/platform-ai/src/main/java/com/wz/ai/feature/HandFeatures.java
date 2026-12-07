package com.wz.ai.feature;

/**
 * 手牌特征。只用四维是为了让分桶表的样本密度可控：
 * 3 × 4 × 4 × 7 = 336 个桶，几千局自对弈就能填满大半。
 */
public record HandFeatures(int jokers, int twos, int aces, int rounds) {

    public String bucketKey() {
        return Math.min(Math.max(jokers, 0), 2) + "-" + cap(twos) + "-" + cap(aces) + "-" + roundBucket(rounds);
    }

    private static int cap(int value) {
        return Math.min(Math.max(value, 0), 3);
    }

    private static int roundBucket(int rounds) {
        return Math.min(Math.max(rounds - 6, 0), 6);
    }
}
