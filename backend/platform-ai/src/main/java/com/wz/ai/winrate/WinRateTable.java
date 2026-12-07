package com.wz.ai.winrate;

import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 手牌特征到期望胜率的查表。样本少的桶用启发式先验做平滑，完全没样本的桶走线性启发式兜底。
 */
public final class WinRateTable {

    private static final double PRIOR_WEIGHT = 5.0;

    private final Map<String, double[]> stats = new ConcurrentHashMap<>();
    private volatile boolean frozen;

    public static WinRateTable empty() {
        return new WinRateTable();
    }

    public WinRateTable freeze() {
        this.frozen = true;
        return this;
    }

    public void record(HandRole role, HandFeatures features, boolean win) {
        if (frozen) {
            throw new IllegalStateException("胜率表已冻结，不能继续写入");
        }
        double[] cell = stats.computeIfAbsent(key(role, features), ignored -> new double[2]);
        synchronized (cell) {
            cell[1] += 1;
            if (win) {
                cell[0] += 1;
            }
        }
    }

    public double lookup(HandFeatures features, HandRole role) {
        double prior = heuristic(features, role);
        double[] cell = stats.get(key(role, features));
        if (cell == null) {
            return prior;
        }
        return (cell[0] + prior * PRIOR_WEIGHT) / (cell[1] + PRIOR_WEIGHT);
    }

    public int bucketCount() {
        return stats.size();
    }

    public long sampleCount() {
        return stats.values().stream().mapToLong(cell -> (long) cell[1]).sum();
    }

    public void save(Path path) throws IOException {
        StringBuilder builder = new StringBuilder("role,bucket,wins,total\n");
        stats.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    String[] parts = entry.getKey().split("\\|", 2);
                    builder.append(parts[0]).append(',')
                            .append(parts[1]).append(',')
                            .append((long) entry.getValue()[0]).append(',')
                            .append((long) entry.getValue()[1]).append('\n');
                });
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, builder.toString(), StandardCharsets.UTF_8);
    }

    public static WinRateTable load(Path path) throws IOException {
        return fromLines(Files.readAllLines(path, StandardCharsets.UTF_8));
    }

    public static WinRateTable fromLines(List<String> lines) {
        WinRateTable table = new WinRateTable();
        for (int index = 1; index < lines.size(); index++) {
            String line = lines.get(index).trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split(",");
            if (parts.length < 4) {
                throw new IllegalArgumentException("胜率表行格式非法: " + line);
            }
            double wins = Double.parseDouble(parts[2].trim());
            double total = Double.parseDouble(parts[3].trim());
            if (!Double.isFinite(wins) || !Double.isFinite(total) || wins < 0 || total < 0 || wins > total) {
                throw new IllegalArgumentException("胜率表数值非法: " + line);
            }
            table.stats.put(parts[0].trim() + "|" + parts[1].trim(), new double[]{wins, total});
        }
        return table;
    }

    /**
     * 没有样本时的线性估计，保证任何手牌都能给出一个连续的胜率。
     */
    public static double heuristic(HandFeatures features, HandRole role) {
        double value = 0.5
                + 0.07 * features.jokers()
                + 0.03 * (features.twos() - 1)
                + 0.02 * (features.aces() - 1)
                - 0.04 * (features.rounds() - 9);
        if (role == HandRole.FARMER) {
            value -= 0.015;
        }
        return Math.min(0.95, Math.max(0.05, value));
    }

    private static String key(HandRole role, HandFeatures features) {
        return role.name() + "|" + features.bucketKey();
    }
}
