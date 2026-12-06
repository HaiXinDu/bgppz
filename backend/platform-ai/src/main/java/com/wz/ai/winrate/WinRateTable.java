package com.wz.ai.winrate;

import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 手牌特征到期望胜率的查表。样本少的桶用先验做平滑，完全没样本的桶走线性启发式兜底。
 */
public final class WinRateTable {

    private static final double PRIOR_WEIGHT = 5.0;
    private static final double PRIOR_WINRATE = 0.5;

    private final Map<String, double[]> stats = new HashMap<>();

    public static WinRateTable empty() {
        return new WinRateTable();
    }

    public void record(HandRole role, HandFeatures features, boolean win) {
        double[] cell = stats.computeIfAbsent(key(role, features), ignored -> new double[2]);
        cell[1] += 1;
        if (win) {
            cell[0] += 1;
        }
    }

    public double lookup(HandFeatures features, HandRole role) {
        double[] cell = stats.get(key(role, features));
        if (cell == null) {
            return heuristic(features, role);
        }
        return (cell[0] + PRIOR_WINRATE * PRIOR_WEIGHT) / (cell[1] + PRIOR_WEIGHT);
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
            double[] cell = new double[2];
            cell[0] = Double.parseDouble(parts[2]);
            cell[1] = Double.parseDouble(parts[3]);
            table.stats.put(parts[0] + "|" + parts[1], cell);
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
