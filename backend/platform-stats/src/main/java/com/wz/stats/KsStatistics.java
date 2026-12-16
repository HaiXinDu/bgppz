package com.wz.stats;

import java.util.Arrays;

/**
 * 双样本 KS 检验。用于判断某个用户的手牌期望胜率分布是否显著偏离平台基线，
 * 是发现「定向放水」类异常的最后一道防线。
 */
public final class KsStatistics {

    private KsStatistics() {
    }

    public static double[] prepareSorted(double[] values) {
        if (values == null || values.length == 0) {
            return new double[0];
        }
        double[] buf = new double[values.length];
        int len = 0;
        for (double v : values) {
            if (Double.isFinite(v)) {
                buf[len++] = v;
            }
        }
        if (len == 0) {
            return new double[0];
        }
        double[] trimmed = len == buf.length ? buf : Arrays.copyOf(buf, len);
        Arrays.sort(trimmed);
        return trimmed;
    }

    public static double statistic(double[] left, double[] right) {
        if (left == null || right == null || left.length == 0 || right.length == 0) {
            return 0;
        }
        return statisticSorted(prepareSorted(left), prepareSorted(right));
    }

    /**
     * 对已过滤非有限值并升序排序的两个样本执行 O(N + M) KS 检验，避免在多用户循环中重复排序基线。
     */
    public static double statisticSorted(double[] a, double[] b) {
        if (a == null || b == null || a.length == 0 || b.length == 0) {
            return 0;
        }
        double d = 0;
        int i = 0;
        int j = 0;
        double invA = 1.0 / a.length;
        double invB = 1.0 / b.length;
        while (i < a.length && j < b.length) {
            double value = Math.min(a[i], b[j]);
            while (i < a.length && a[i] <= value) {
                i++;
            }
            while (j < b.length && b[j] <= value) {
                j++;
            }
            double diff = Math.abs(i * invA - j * invB);
            if (diff > d) {
                d = diff;
            }
        }
        return d;
    }

    /**
     * 双样本 KS 的渐近 p 值，采用 Numerical Recipes 的修正形式。
     */
    public static double pValue(double d, int n, int m) {
        if (n <= 0 || m <= 0 || !Double.isFinite(d) || d <= 0) {
            return 1;
        }
        double en = Math.sqrt((double) n * m / ((double) n + m));
        double lambda = (en + 0.12 + 0.11 / en) * d;
        if (lambda < 0.27) {
            return 1.0;
        }
        double a2 = -2.0 * lambda * lambda;
        double sum = 0;
        double termPrev = 0;
        double sign = 2.0;
        for (int j = 1; j <= 100; j++) {
            double term = sign * Math.exp(a2 * j * j);
            sum += term;
            if (Math.abs(term) <= 1e-12 * Math.abs(sum) || Math.abs(term) <= 1e-16 * termPrev) {
                return Math.min(1.0, Math.max(0.0, sum));
            }
            sign = -sign;
            termPrev = Math.abs(term);
        }
        return 1.0;
    }
}
