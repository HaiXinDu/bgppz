package com.wz.slot;

import com.wz.common.crypto.ProvableRandom;
import org.springframework.stereotype.Component;

import com.wz.score.game.rules.RoundRules;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 3×3 五线经典老虎机核心引擎：纯函数判奖 + 承诺揭示种子派生。
 */
@Component
public class SlotEngine {

    public static final int GRID_SIZE = 3;
    public static final int LINE_COUNT = 5;
    private final RoundRules.Snapshot rules;
    private final int totalWeight;

    public SlotEngine() {
        this(RoundRules.builtIn(5).current("slot", 0));
    }

    public SlotEngine(RoundRules.Snapshot rules) {
        this.rules = rules;
        this.totalWeight = java.util.Arrays.stream(SlotSymbol.values()).mapToInt(this::weight).sum();
    }

    public int weight(SlotSymbol symbol) { return rules.multiplier("weights", symbol); }
    public int payout3(SlotSymbol symbol) { return rules.multiplier("payout3", symbol); }
    public int payout2(SlotSymbol symbol) {
        return symbol == SlotSymbol.CHERRY ? rules.number("cherryPayout2") : 0;
    }

    /** Expected line return before the per-spin cap and bet rounding. */
    public double theoreticalRtp() {
        double expected = 0;
        for (var a : SlotSymbol.values()) {
            for (var b : SlotSymbol.values()) {
                for (var c : SlotSymbol.values()) {
                    LineMatch match = matchLine(a, b, c);
                    if (match != null) {
                        expected += (double) weight(a) * weight(b) * weight(c) * match.multiplier();
                    }
                }
            }
        }
        return Math.round(expected / Math.pow(totalWeight, 3) * 10000) / 100.0;
    }

    private static final List<PaylineDef> PAYLINES = List.of(
            new PaylineDef(1, "上横线", new int[][]{{0, 0}, {0, 1}, {0, 2}}),
            new PaylineDef(2, "中横线", new int[][]{{1, 0}, {1, 1}, {1, 2}}),
            new PaylineDef(3, "下横线", new int[][]{{2, 0}, {2, 1}, {2, 2}}),
            new PaylineDef(4, "主对角", new int[][]{{0, 0}, {1, 1}, {2, 2}}),
            new PaylineDef(5, "副对角", new int[][]{{2, 0}, {1, 1}, {0, 2}})
    );


    public SpinOutcome spin(int betAmount, int maxPayout) {
        String serverSeed = ProvableRandom.newServerSeed();
        return spinWithSeed(serverSeed, betAmount, maxPayout);
    }

    public SpinOutcome spinWithSeed(String serverSeed, int betAmount, int maxPayout) {
        SlotSymbol[][] matrix = new SlotSymbol[GRID_SIZE][GRID_SIZE];
        List<List<String>> gridNames = new ArrayList<>(GRID_SIZE);
        for (int r = 0; r < GRID_SIZE; r++) {
            List<String> row = new ArrayList<>(GRID_SIZE);
            for (int c = 0; c < GRID_SIZE; c++) {
                int roll = ProvableRandom.nextInt(serverSeed, "slot:" + r + ":" + c, totalWeight);
                SlotSymbol symbol = pickByWeight(roll);
                matrix[r][c] = symbol;
                row.add(symbol.name());
            }
            gridNames.add(List.copyOf(row));
        }
        return evaluate(matrix, gridNames, betAmount, maxPayout, serverSeed);
    }

    SpinOutcome evaluate(SlotSymbol[][] matrix, int betAmount, int maxPayout, String serverSeed) {
        List<List<String>> gridNames = new ArrayList<>(GRID_SIZE);
        for (int r = 0; r < GRID_SIZE; r++) {
            List<String> row = new ArrayList<>(GRID_SIZE);
            for (int c = 0; c < GRID_SIZE; c++) {
                row.add(matrix[r][c].name());
            }
            gridNames.add(List.copyOf(row));
        }
        return evaluate(matrix, gridNames, betAmount, maxPayout, serverSeed);
    }

    private SpinOutcome evaluate(SlotSymbol[][] matrix, List<List<String>> gridNames,
                                 int betAmount, int maxPayout, String serverSeed) {
        int lineBet = Math.max(1, betAmount / LINE_COUNT);
        List<WinLine> winLines = new ArrayList<>();
        int totalMultiplier = 0;
        long rawPayout = 0L;

        for (PaylineDef def : PAYLINES) {
            SlotSymbol a = matrix[def.cells[0][0]][def.cells[0][1]];
            SlotSymbol b = matrix[def.cells[1][0]][def.cells[1][1]];
            SlotSymbol c = matrix[def.cells[2][0]][def.cells[2][1]];

            LineMatch match = matchLine(a, b, c);
            if (match != null) {
                long linePayout = (long) lineBet * match.multiplier();
                totalMultiplier += match.multiplier();
                rawPayout += linePayout;
                List<List<Integer>> cells = List.of(
                        List.of(def.cells[0][0], def.cells[0][1]),
                        List.of(def.cells[1][0], def.cells[1][1]),
                        List.of(def.cells[2][0], def.cells[2][1])
                );
                winLines.add(new WinLine(def.index(), def.name(), match.symbol().name(),
                        match.count(), match.multiplier(), linePayout, cells));
            }
        }

        int cappedPayout = maxPayout > 0
                ? (int) Math.min(rawPayout, maxPayout)
                : (int) Math.min(rawPayout, Integer.MAX_VALUE);
        String seedCommit = ProvableRandom.commit(serverSeed);
        return new SpinOutcome(List.copyOf(gridNames), List.copyOf(winLines),
                totalMultiplier, cappedPayout, serverSeed, seedCommit);
    }

    private LineMatch matchLine(SlotSymbol a, SlotSymbol b, SlotSymbol c) {
        if (a == SlotSymbol.WILD && b == SlotSymbol.WILD && c == SlotSymbol.WILD) {
            return new LineMatch(SlotSymbol.WILD, 3, payout3(SlotSymbol.WILD));
        }
        Set<SlotSymbol> nonWilds = EnumSet.noneOf(SlotSymbol.class);
        if (a != SlotSymbol.WILD) nonWilds.add(a);
        if (b != SlotSymbol.WILD) nonWilds.add(b);
        if (c != SlotSymbol.WILD) nonWilds.add(c);

        if (nonWilds.size() == 1) {
            SlotSymbol target = nonWilds.iterator().next();
            return new LineMatch(target, 3, payout3(target));
        }
        boolean leftCherry = (a == SlotSymbol.CHERRY || a == SlotSymbol.WILD)
                && (b == SlotSymbol.CHERRY || b == SlotSymbol.WILD);
        if (leftCherry) {
            return new LineMatch(SlotSymbol.CHERRY, 2, payout2(SlotSymbol.CHERRY));
        }
        return null;
    }

    private SlotSymbol pickByWeight(int roll) {
        int acc = 0;
        for (SlotSymbol symbol : SlotSymbol.values()) {
            acc += weight(symbol);
            if (roll < acc) {
                return symbol;
            }
        }
        return SlotSymbol.CHERRY;
    }

    public static List<PaylineInfo> paylines() {
        List<PaylineInfo> infos = new ArrayList<>(PAYLINES.size());
        for (PaylineDef def : PAYLINES) {
            List<List<Integer>> cells = List.of(
                    List.of(def.cells[0][0], def.cells[0][1]),
                    List.of(def.cells[1][0], def.cells[1][1]),
                    List.of(def.cells[2][0], def.cells[2][1])
            );
            infos.add(new PaylineInfo(def.index(), def.name(), cells));
        }
        return infos;
    }

    private record PaylineDef(int index, String name, int[][] cells) {
    }

    private record LineMatch(SlotSymbol symbol, int count, int multiplier) {
    }

    public record PaylineInfo(int lineIndex, String lineName, List<List<Integer>> cells) {
    }

    public record WinLine(int lineIndex, String lineName, String symbol, int count,
                          int multiplier, long payout, List<List<Integer>> cells) {
    }

    public record SpinOutcome(List<List<String>> grid, List<WinLine> winLines,
                              int totalMultiplier, int payoutAmount,
                              String serverSeed, String seedCommit) {
    }
}
