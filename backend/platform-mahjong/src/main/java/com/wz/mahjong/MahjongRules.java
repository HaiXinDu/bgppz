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
        int s0 = suitSum(counts, 0);
        int s1 = suitSum(counts, 9);
        int s2 = suitSum(counts, 18);
        if (s0 + s1 + s2 != expectedHandCount) {
            return false;
        }
        boolean noMelds = melds == null || melds.isEmpty();
        if (noMelds && isSevenPairsUnchecked(counts)) {
            return true;
        }
        return canWinStandard(counts, s0, s1, s2);
    }

    private static boolean canWinStandard(int[] counts, int s0, int s1, int s2) {
        int r0 = s0 % 3;
        int r1 = s1 % 3;
        int r2 = s2 % 3;
        // 合法胡牌必须恰好一个花色余 2（含将牌），另外两个花色余 0
        int pairSuit;
        if (r0 == 2 && r1 == 0 && r2 == 0) {
            pairSuit = 0;
        } else if (r1 == 2 && r0 == 0 && r2 == 0) {
            pairSuit = 1;
        } else if (r2 == 2 && r0 == 0 && r1 == 0) {
            pairSuit = 2;
        } else {
            return false;
        }
        // 先验证不含将牌的两个花色能否直接拆成纯面子
        if (pairSuit != 0 && s0 > 0 && !canFormSuitMelds(counts, 0)) {
            return false;
        }
        if (pairSuit != 1 && s1 > 0 && !canFormSuitMelds(counts, 9)) {
            return false;
        }
        if (pairSuit != 2 && s2 > 0 && !canFormSuitMelds(counts, 18)) {
            return false;
        }
        int start = pairSuit * 9;
        for (int t = start; t < start + 9; t++) {
            if (counts[t] >= 2) {
                counts[t] -= 2;
                boolean ok = canFormSuitMelds(counts, start);
                counts[t] += 2;
                if (ok) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 单花色 9 种点数纯面子判定：O(9) 零分配无递归贪心判定（数学上与回溯完全等价）。
     */
    private static boolean canFormSuitMelds(int[] counts, int offset) {
        int c0 = counts[offset];
        int c1 = counts[offset + 1];
        int c2 = counts[offset + 2];
        int c3 = counts[offset + 3];
        int c4 = counts[offset + 4];
        int c5 = counts[offset + 5];
        int c6 = counts[offset + 6];
        int c7 = counts[offset + 7];
        int c8 = counts[offset + 8];

        int r;
        r = c0 % 3; if (r > 0) { c1 -= r; c2 -= r; if (c1 < 0 || c2 < 0) return false; }
        r = c1 % 3; if (r > 0) { c2 -= r; c3 -= r; if (c2 < 0 || c3 < 0) return false; }
        r = c2 % 3; if (r > 0) { c3 -= r; c4 -= r; if (c3 < 0 || c4 < 0) return false; }
        r = c3 % 3; if (r > 0) { c4 -= r; c5 -= r; if (c4 < 0 || c5 < 0) return false; }
        r = c4 % 3; if (r > 0) { c5 -= r; c6 -= r; if (c5 < 0 || c6 < 0) return false; }
        r = c5 % 3; if (r > 0) { c6 -= r; c7 -= r; if (c6 < 0 || c7 < 0) return false; }
        r = c6 % 3; if (r > 0) { c7 -= r; c8 -= r; if (c7 < 0 || c8 < 0) return false; }
        return (c7 % 3) == 0 && (c8 % 3) == 0;
    }

    private static int suitSum(int[] counts, int offset) {
        return counts[offset] + counts[offset + 1] + counts[offset + 2]
                + counts[offset + 3] + counts[offset + 4] + counts[offset + 5]
                + counts[offset + 6] + counts[offset + 7] + counts[offset + 8];
    }

    private static boolean isSevenPairsUnchecked(int[] counts) {
        for (int c : counts) {
            if ((c & 1) != 0) {
                return false;
            }
        }
        return true;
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
        int s0 = suitSum(counts13, 0);
        int s1 = suitSum(counts13, 9);
        int s2 = suitSum(counts13, 18);
        if (s0 + s1 + s2 != expected) {
            return List.of();
        }
        boolean noMelds = melds == null || melds.isEmpty();
        int oddCount = 0;
        int oddTile = -1;
        if (noMelds) {
            for (int i = 0; i < MahjongTile.TYPE_COUNT; i++) {
                if ((counts13[i] & 1) != 0) {
                    oddCount++;
                    oddTile = i;
                }
            }
        }
        List<Integer> list = null;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (counts13[t] >= 4) {
                continue;
            }
            boolean win = false;
            if (noMelds && oddCount == 1 && oddTile == t) {
                win = true;
            } else {
                int ns0 = s0 + (t < 9 ? 1 : 0);
                int ns1 = s1 + (t >= 9 && t < 18 ? 1 : 0);
                int ns2 = s2 + (t >= 18 ? 1 : 0);
                int r0 = ns0 % 3, r1 = ns1 % 3, r2 = ns2 % 3;
                if ((r0 == 2 && r1 == 0 && r2 == 0)
                        || (r1 == 2 && r0 == 0 && r2 == 0)
                        || (r2 == 2 && r0 == 0 && r1 == 0)) {
                    counts13[t]++;
                    win = canWinStandard(counts13, ns0, ns1, ns2);
                    counts13[t]--;
                }
            }
            if (win) {
                if (list == null) {
                    list = new ArrayList<>(4);
                }
                list.add(t);
            }
        }
        return list == null ? List.of() : List.copyOf(list);
    }

    /**
     * 零分配听牌数量统计（供机器人选牌热循环使用）。
     */
    public static int tingCount(int[] counts13, List<MahjongMeld> melds) {
        int expected = 13 - (melds == null ? 0 : melds.size()) * 3;
        int s0 = suitSum(counts13, 0);
        int s1 = suitSum(counts13, 9);
        int s2 = suitSum(counts13, 18);
        if (s0 + s1 + s2 != expected) {
            return 0;
        }
        boolean noMelds = melds == null || melds.isEmpty();
        int oddCount = 0;
        int oddTile = -1;
        if (noMelds) {
            for (int i = 0; i < MahjongTile.TYPE_COUNT; i++) {
                if ((counts13[i] & 1) != 0) {
                    oddCount++;
                    oddTile = i;
                }
            }
        }
        int total = 0;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (counts13[t] >= 4) {
                continue;
            }
            if (noMelds && oddCount == 1 && oddTile == t) {
                total++;
                continue;
            }
            int ns0 = s0 + (t < 9 ? 1 : 0);
            int ns1 = s1 + (t >= 9 && t < 18 ? 1 : 0);
            int ns2 = s2 + (t >= 18 ? 1 : 0);
            int r0 = ns0 % 3, r1 = ns1 % 3, r2 = ns2 % 3;
            if ((r0 == 2 && r1 == 0 && r2 == 0)
                    || (r1 == 2 && r0 == 0 && r2 == 0)
                    || (r2 == 2 && r0 == 0 && r1 == 0)) {
                counts13[t]++;
                if (canWinStandard(counts13, ns0, ns1, ns2)) {
                    total++;
                }
                counts13[t]--;
            }
        }
        return total;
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
