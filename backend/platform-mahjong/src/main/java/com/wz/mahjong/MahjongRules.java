package com.wz.mahjong;

import java.util.ArrayList;
import java.util.List;

/**
 * 经典推倒胡规则引擎：胡牌判定、听牌计算、番型识别与得分计算。
 */
public final class MahjongRules {

    private MahjongRules() {
    }

    public static boolean canWin(int[] counts, List<MahjongMeld> melds) {
        int expectedHandCount = 14 - (melds == null ? 0 : melds.size()) * 3;
        int sum = sumCounts(counts);
        if (sum != expectedHandCount) {
            return false;
        }
        if ((melds == null || melds.isEmpty()) && isSevenPairs(counts)) {
            return true;
        }
        int[] copy = counts.clone();
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (copy[t] >= 2) {
                copy[t] -= 2;
                if (canFormMelds(copy, 0)) {
                    return true;
                }
                copy[t] += 2;
            }
        }
        return false;
    }

    public static boolean isSevenPairs(int[] counts) {
        int sum = 0;
        for (int c : counts) {
            if (c != 0 && c != 2 && c != 4) {
                return false;
            }
            sum += c;
        }
        return sum == 14;
    }

    public static List<Integer> tingTiles(int[] counts13, List<MahjongMeld> melds) {
        int expected = 13 - (melds == null ? 0 : melds.size()) * 3;
        if (sumCounts(counts13) != expected) {
            return List.of();
        }
        List<Integer> list = new ArrayList<>();
        int[] probe = counts13.clone();
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (probe[t] >= 4) {
                continue;
            }
            probe[t]++;
            if (canWin(probe, melds)) {
                list.add(t);
            }
            probe[t]--;
        }
        return List.copyOf(list);
    }

    public static WinEvaluation evaluateWin(int[] counts, List<MahjongMeld> melds,
                                            boolean selfDraw, boolean afterKong,
                                            int baseScore, int maxPayout) {
        if (!canWin(counts, melds)) {
            throw new IllegalArgumentException("Hand is not a winning hand");
        }
        List<MahjongMeld> safeMelds = melds == null ? List.of() : melds;
        List<String> fans = new ArrayList<>();
        int totalFan = 0;

        boolean sevenPairs = safeMelds.isEmpty() && isSevenPairs(counts);
        if (sevenPairs) {
            boolean hasFour = false;
            for (int c : counts) {
                if (c == 4) {
                    hasFour = true;
                    break;
                }
            }
            if (hasFour) {
                fans.add("豪华七对");
                totalFan += 3;
            } else {
                fans.add("七对");
                totalFan += 2;
            }
        } else if (isAllPongs(counts)) {
            fans.add("碰碰胡");
            totalFan += 2;
        }

        if (isPureSuit(counts, safeMelds)) {
            fans.add("清一色");
            totalFan += 3;
        }

        boolean concealed = safeMelds.stream().noneMatch(m -> !"CONCEALED_KONG".equals(m.type()));
        if (concealed && !sevenPairs) {
            fans.add("门前清");
            totalFan += 1;
        }

        if (selfDraw) {
            fans.add("自摸");
            totalFan += 1;
        }
        if (afterKong) {
            fans.add("杠上开花");
            totalFan += 1;
        }

        if (fans.isEmpty()) {
            fans.add("平胡");
        }

        int multiplier = 1 << Math.min(totalFan, 5);
        long raw = (long) baseScore * multiplier;
        int score = maxPayout > 0
                ? (int) Math.min(raw, maxPayout)
                : (int) Math.min(raw, Integer.MAX_VALUE);
        return new WinEvaluation(totalFan, multiplier, List.copyOf(fans), score);
    }

    private static boolean canFormMelds(int[] counts, int idx) {
        while (idx < MahjongTile.TYPE_COUNT && counts[idx] == 0) {
            idx++;
        }
        if (idx == MahjongTile.TYPE_COUNT) {
            return true;
        }
        if (counts[idx] >= 3) {
            counts[idx] -= 3;
            if (canFormMelds(counts, idx)) {
                counts[idx] += 3;
                return true;
            }
            counts[idx] += 3;
        }
        if ((idx % 9) <= 6 && counts[idx + 1] > 0 && counts[idx + 2] > 0) {
            counts[idx]--;
            counts[idx + 1]--;
            counts[idx + 2]--;
            if (canFormMelds(counts, idx)) {
                counts[idx]++;
                counts[idx + 1]++;
                counts[idx + 2]++;
                return true;
            }
            counts[idx]++;
            counts[idx + 1]++;
            counts[idx + 2]++;
        }
        return false;
    }

    private static boolean isAllPongs(int[] counts) {
        int[] copy = counts.clone();
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (copy[t] >= 2) {
                copy[t] -= 2;
                boolean ok = true;
                for (int c : copy) {
                    if (c != 0 && c != 3) {
                        ok = false;
                        break;
                    }
                }
                copy[t] += 2;
                if (ok) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isPureSuit(int[] counts, List<MahjongMeld> melds) {
        int suit = -1;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (counts[t] > 0) {
                int s = MahjongTile.suitOf(t);
                if (suit == -1) {
                    suit = s;
                } else if (suit != s) {
                    return false;
                }
            }
        }
        for (MahjongMeld meld : melds) {
            int s = MahjongTile.suitOf(meld.tile());
            if (suit == -1) {
                suit = s;
            } else if (suit != s) {
                return false;
            }
        }
        return suit != -1;
    }

    private static int sumCounts(int[] counts) {
        int sum = 0;
        for (int c : counts) {
            sum += c;
        }
        return sum;
    }

    public record WinEvaluation(int totalFan, int multiplier, List<String> fanNames, int score) {
    }
}
