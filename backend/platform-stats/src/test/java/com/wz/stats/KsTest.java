package com.wz.stats;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class KsTest {

    @Test
    @DisplayName("同分布样本的统计量应很小")
    void sameDistributionHasSmallStatistic() {
        Random random = new Random(7);
        double[] left = new double[200];
        double[] right = new double[200];
        for (int index = 0; index < 200; index++) {
            left[index] = random.nextDouble();
            right[index] = random.nextDouble();
        }
        double d = KsStatistics.statistic(left, right);
        assertThat(d).isLessThan(0.2);
        assertThat(KsStatistics.pValue(d, left.length, right.length)).isGreaterThan(0.01);
    }

    @Test
    @DisplayName("明显偏移的样本会被判为异常")
    void shiftedDistributionIsDetected() {
        double[] normal = new double[300];
        double[] boosted = new double[300];
        for (int index = 0; index < 300; index++) {
            normal[index] = 0.40 + index * 0.0002;
            boosted[index] = 0.55 + index * 0.0002;
        }
        double d = KsStatistics.statistic(boosted, normal);
        assertThat(d).isGreaterThan(0.5);
        assertThat(KsStatistics.pValue(d, 300, 300)).isLessThan(0.01);
    }

    @Test
    @DisplayName("完全相同的样本统计量为零")
    void identicalSamples() {
        double[] samples = {0.4, 0.45, 0.5, 0.55, 0.6};
        assertThat(KsStatistics.statistic(samples, samples)).isZero();
        assertThat(KsStatistics.pValue(0, 5, 5)).isEqualTo(1.0);
    }

    @Test
    @DisplayName("空样本不会抛异常")
    void emptySamples() {
        assertThat(KsStatistics.statistic(new double[0], new double[]{0.5})).isZero();
        assertThat(KsStatistics.pValue(0.3, 0, 10)).isEqualTo(1.0);
    }

    @Test
    @DisplayName("NaN 样本不死循环且极小统计量不会误报")
    void nanSafeAndSmallLambdaDoesNotFalsePositive() {
        double[] withNan = {0.5, Double.NaN, 0.6};
        double[] normal = {0.4, 0.5, 0.7};
        assertThat(KsStatistics.statistic(withNan, normal)).isBetween(0.0, 1.0);
        assertThat(KsStatistics.pValue(Double.NaN, 100, 100)).isEqualTo(1.0);
        assertThat(KsStatistics.pValue(0.0001, 50, 5000)).isEqualTo(1.0);
        assertThat(KsStatistics.pValue(0.001, 50, 5000)).isEqualTo(1.0);
    }
}
