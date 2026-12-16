package com.wz.holdem;

import java.util.List;

/**
 * 德州扑克手牌评估器：
 * <ul>
 *     <li>支持 5 张标准牌型判定与 5~7 张牌中七选五最大牌型穷举比较</li>
 *     <li>严格覆盖皇家同花顺 &gt; 同花顺 &gt; 四条 &gt; 葫芦 &gt; 同花 &gt; 顺子 &gt; 三条 &gt; 两对 &gt; 一对 &gt; 高牌</li>
 *     <li>支持 A-2-3-4-5 轮顺（按 5 高顺计算）与踢脚牌精确比较</li>
 * </ul>
 */
public class HoldemEvaluator {

    private static final int CAT_HIGH_CARD = 0;
    private static final int CAT_ONE_PAIR = 1;
    private static final int CAT_TWO_PAIR = 2;
    private static final int CAT_THREE_OF_A_KIND = 3;
    private static final int CAT_STRAIGHT = 4;
    private static final int CAT_FLUSH = 5;
    private static final int CAT_FULL_HOUSE = 6;
    private static final int CAT_FOUR_OF_A_KIND = 7;
    private static final int CAT_STRAIGHT_FLUSH = 8;
    private static final int CAT_ROYAL_FLUSH = 9;

    /**
     * 预计算 13-bit 点数掩码（bit 0 = 2 ... bit 12 = A）对应的最高顺子点数（0 表示无顺子，5~14）。
     */
    private static final byte[] STRAIGHT_HIGH = new byte[1 << 13];
    /**
     * 预计算 13-bit 点数掩码中最高的 5 个点数打包（20 bits：4 bits/rank），用于同花与高牌 O(1) 取值。
     */
    private static final int[] TOP5_PACKED = new int[1 << 13];

    static {
        for (int mask = 0; mask < (1 << 13); mask++) {
            int high = 0;
            // bit 8..12 = 10..A -> rank 14, down to bit 0..4 = 2..6 -> rank 6
            for (int topBit = 12; topBit >= 4; topBit--) {
                int five = 0x1F << (topBit - 4);
                if ((mask & five) == five) {
                    high = topBit + 2;
                    break;
                }
            }
            // A-2-3-4-5 轮顺: bit 12 (A) + bits 0..3 (2,3,4,5) = 0x100F
            if (high == 0 && (mask & 0x100F) == 0x100F) {
                high = 5;
            }
            STRAIGHT_HIGH[mask] = (byte) high;

            int packed = 0;
            int found = 0;
            for (int bit = 12; bit >= 0 && found < 5; bit--) {
                if ((mask & (1 << bit)) != 0) {
                    packed = (packed << 4) | (bit + 2);
                    found++;
                }
            }
            while (found < 5) {
                packed <<= 4;
                found++;
            }
            TOP5_PACKED[mask] = packed;
        }
    }

    public enum HandCategory {
        HIGH_CARD("高牌"),
        ONE_PAIR("一对"),
        TWO_PAIR("两对"),
        THREE_OF_A_KIND("三条"),
        STRAIGHT("顺子"),
        FLUSH("同花"),
        FULL_HOUSE("葫芦"),
        FOUR_OF_A_KIND("四条"),
        STRAIGHT_FLUSH("同花顺"),
        ROYAL_FLUSH("皇家同花顺");

        private final String label;

        HandCategory(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static String labelOf(String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            try {
                return valueOf(name).label();
            } catch (IllegalArgumentException e) {
                return name;
            }
        }
    }

    public record EvaluatedHand(
            HandCategory category,
            List<Integer> tiebreakers,
            List<String> bestFive
    ) implements Comparable<EvaluatedHand> {

        @Override
        public int compareTo(EvaluatedHand other) {
            int cmp = Integer.compare(this.category.ordinal(), other.category.ordinal());
            if (cmp != 0) {
                return cmp;
            }
            int len = Math.min(this.tiebreakers.size(), other.tiebreakers.size());
            for (int i = 0; i < len; i++) {
                int t = Integer.compare(this.tiebreakers.get(i), other.tiebreakers.get(i));
                if (t != 0) {
                    return t;
                }
            }
            return Integer.compare(this.tiebreakers.size(), other.tiebreakers.size());
        }
    }

    /**
     * 将单张牌编码为紧凑整数：bits 4..5 = 花色(0..3)，bits 0..3 = 点数(2..14)。
     */
    public static int encodeCard(String card) {
        if (card == null || card.length() < 2) {
            throw new IllegalArgumentException("无效牌面: " + card);
        }
        int suit = switch (card.charAt(0)) {
            case 'S' -> 0;
            case 'H' -> 1;
            case 'D' -> 2;
            case 'C' -> 3;
            default -> card.charAt(0) & 0x3;
        };
        int rank = parseRankFast(card);
        return (suit << 4) | rank;
    }

    private static int parseRankFast(String card) {
        int len = card.length();
        char c1 = card.charAt(1);
        if (len == 2) {
            return switch (c1) {
                case 'A' -> 14;
                case 'K' -> 13;
                case 'Q' -> 12;
                case 'J' -> 11;
                case '2', '3', '4', '5', '6', '7', '8', '9' -> c1 - '0';
                default -> Integer.parseInt(card.substring(1));
            };
        }
        if (len == 3 && c1 == '1' && card.charAt(2) == '0') {
            return 10;
        }
        return Integer.parseInt(card.substring(1));
    }

    /**
     * 零堆分配的 7 张牌直接评估：返回与 {@link EvaluatedHand#compareTo} 严格同序的 24-bit 分值。
     */
    public static int evaluateScore7(int c0, int c1, int c2, int c3, int c4, int c5, int c6) {
        // 每种点数(2..14)的计数打包进单个 64-bit long：rank r 占 bits [(r-2)*4 .. (r-2)*4+3]
        long rankCounts = 0L;
        int s0 = 0, s1 = 0, s2 = 0, s3 = 0;
        int m0 = 0, m1 = 0, m2 = 0, m3 = 0;
        int r, s, bit;

        r = c0 & 0xF; s = c0 >>> 4; bit = 1 << (r - 2); rankCounts += 1L << ((r - 2) << 2);
        if (s == 0) { s0++; m0 |= bit; } else if (s == 1) { s1++; m1 |= bit; } else if (s == 2) { s2++; m2 |= bit; } else { s3++; m3 |= bit; }

        r = c1 & 0xF; s = c1 >>> 4; bit = 1 << (r - 2); rankCounts += 1L << ((r - 2) << 2);
        if (s == 0) { s0++; m0 |= bit; } else if (s == 1) { s1++; m1 |= bit; } else if (s == 2) { s2++; m2 |= bit; } else { s3++; m3 |= bit; }

        r = c2 & 0xF; s = c2 >>> 4; bit = 1 << (r - 2); rankCounts += 1L << ((r - 2) << 2);
        if (s == 0) { s0++; m0 |= bit; } else if (s == 1) { s1++; m1 |= bit; } else if (s == 2) { s2++; m2 |= bit; } else { s3++; m3 |= bit; }

        r = c3 & 0xF; s = c3 >>> 4; bit = 1 << (r - 2); rankCounts += 1L << ((r - 2) << 2);
        if (s == 0) { s0++; m0 |= bit; } else if (s == 1) { s1++; m1 |= bit; } else if (s == 2) { s2++; m2 |= bit; } else { s3++; m3 |= bit; }

        r = c4 & 0xF; s = c4 >>> 4; bit = 1 << (r - 2); rankCounts += 1L << ((r - 2) << 2);
        if (s == 0) { s0++; m0 |= bit; } else if (s == 1) { s1++; m1 |= bit; } else if (s == 2) { s2++; m2 |= bit; } else { s3++; m3 |= bit; }

        r = c5 & 0xF; s = c5 >>> 4; bit = 1 << (r - 2); rankCounts += 1L << ((r - 2) << 2);
        if (s == 0) { s0++; m0 |= bit; } else if (s == 1) { s1++; m1 |= bit; } else if (s == 2) { s2++; m2 |= bit; } else { s3++; m3 |= bit; }

        r = c6 & 0xF; s = c6 >>> 4; bit = 1 << (r - 2); rankCounts += 1L << ((r - 2) << 2);
        if (s == 0) { s0++; m0 |= bit; } else if (s == 1) { s1++; m1 |= bit; } else if (s == 2) { s2++; m2 |= bit; } else { s3++; m3 |= bit; }

        int flushMask = 0;
        if (s0 >= 5) flushMask = m0;
        else if (s1 >= 5) flushMask = m1;
        else if (s2 >= 5) flushMask = m2;
        else if (s3 >= 5) flushMask = m3;

        if (flushMask != 0) {
            int sf = STRAIGHT_HIGH[flushMask];
            if (sf > 0) {
                return sf == 14 ? ((CAT_ROYAL_FLUSH << 20) | (14 << 16))
                        : ((CAT_STRAIGHT_FLUSH << 20) | (sf << 16));
            }
        }

        int quad = 0;
        int trips1 = 0;
        int trips2 = 0;
        int pair1 = 0;
        int pair2 = 0;

        for (int idx = 12; idx >= 0; idx--) {
            int cnt = (int) ((rankCounts >>> (idx << 2)) & 0xFL);
            if (cnt == 0) {
                continue;
            }
            int rank = idx + 2;
            if (cnt == 4) {
                quad = rank;
            } else if (cnt == 3) {
                if (trips1 == 0) trips1 = rank;
                else trips2 = rank;
            } else if (cnt == 2) {
                if (pair1 == 0) pair1 = rank;
                else if (pair2 == 0) pair2 = rank;
            }
        }

        int allMask = m0 | m1 | m2 | m3;

        if (quad != 0) {
            int kicker = highestRankExcluding(allMask, quad, 0);
            return (CAT_FOUR_OF_A_KIND << 20) | (quad << 16) | (kicker << 12);
        }

        if (trips1 != 0) {
            int fhPair = Math.max(trips2, pair1);
            if (fhPair != 0) {
                return (CAT_FULL_HOUSE << 20) | (trips1 << 16) | (fhPair << 12);
            }
        }

        if (flushMask != 0) {
            return (CAT_FLUSH << 20) | TOP5_PACKED[flushMask];
        }

        int straightHigh = STRAIGHT_HIGH[allMask];
        if (straightHigh > 0) {
            return (CAT_STRAIGHT << 20) | (straightHigh << 16);
        }

        if (trips1 != 0) {
            int k1 = highestRankExcluding(allMask, trips1, 0);
            int k2 = highestRankExcluding(allMask, trips1, k1);
            return (CAT_THREE_OF_A_KIND << 20) | (trips1 << 16) | (k1 << 12) | (k2 << 8);
        }

        if (pair2 != 0) {
            int k1 = highestRankExcluding(allMask, pair1, pair2);
            return (CAT_TWO_PAIR << 20) | (pair1 << 16) | (pair2 << 12) | (k1 << 8);
        }

        if (pair1 != 0) {
            int rem = allMask & ~(1 << (pair1 - 2));
            int top3 = TOP5_PACKED[rem] >>> 8; // 3 nibbles in bits 0..11
            return (CAT_ONE_PAIR << 20) | (pair1 << 16) | (top3 << 4);
        }

        return (CAT_HIGH_CARD << 20) | TOP5_PACKED[allMask];
    }

    private static int highestRankExcluding(int mask, int ex1, int ex2) {
        int m = mask;
        if (ex1 != 0) m &= ~(1 << (ex1 - 2));
        if (ex2 != 0) m &= ~(1 << (ex2 - 2));
        return m == 0 ? 0 : (31 - Integer.numberOfLeadingZeros(m)) + 2;
    }

    private static int evaluateScore5(int c0, int c1, int c2, int c3, int c4) {
        int s0 = c0 >>> 4;
        boolean flush = (c1 >>> 4) == s0 && (c2 >>> 4) == s0 && (c3 >>> 4) == s0 && (c4 >>> 4) == s0;

        int r0 = c0 & 0xF, r1 = c1 & 0xF, r2 = c2 & 0xF, r3 = c3 & 0xF, r4 = c4 & 0xF;
        int mask = (1 << (r0 - 2)) | (1 << (r1 - 2)) | (1 << (r2 - 2)) | (1 << (r3 - 2)) | (1 << (r4 - 2));

        if (Integer.bitCount(mask) == 5) {
            int sh = STRAIGHT_HIGH[mask];
            if (flush) {
                if (sh == 14) return (CAT_ROYAL_FLUSH << 20) | (14 << 16);
                if (sh > 0) return (CAT_STRAIGHT_FLUSH << 20) | (sh << 16);
                return (CAT_FLUSH << 20) | TOP5_PACKED[mask];
            }
            if (sh > 0) {
                return (CAT_STRAIGHT << 20) | (sh << 16);
            }
            return (CAT_HIGH_CARD << 20) | TOP5_PACKED[mask];
        }

        long rc = (1L << ((r0 - 2) << 2))
                + (1L << ((r1 - 2) << 2))
                + (1L << ((r2 - 2) << 2))
                + (1L << ((r3 - 2) << 2))
                + (1L << ((r4 - 2) << 2));
        int quad = 0, trips = 0, p1 = 0, p2 = 0;
        for (int idx = 12; idx >= 0; idx--) {
            int cnt = (int) ((rc >>> (idx << 2)) & 0xFL);
            if (cnt == 4) quad = idx + 2;
            else if (cnt == 3) trips = idx + 2;
            else if (cnt == 2) {
                if (p1 == 0) p1 = idx + 2;
                else p2 = idx + 2;
            }
        }
        if (quad != 0) {
            return (CAT_FOUR_OF_A_KIND << 20) | (quad << 16) | (highestRankExcluding(mask, quad, 0) << 12);
        }
        if (trips != 0 && p1 != 0) {
            return (CAT_FULL_HOUSE << 20) | (trips << 16) | (p1 << 12);
        }
        if (flush) {
            return (CAT_FLUSH << 20) | TOP5_PACKED[mask];
        }
        if (trips != 0) {
            int k1 = highestRankExcluding(mask, trips, 0);
            int k2 = highestRankExcluding(mask, trips, k1);
            return (CAT_THREE_OF_A_KIND << 20) | (trips << 16) | (k1 << 12) | (k2 << 8);
        }
        if (p2 != 0) {
            int k1 = highestRankExcluding(mask, p1, p2);
            return (CAT_TWO_PAIR << 20) | (p1 << 16) | (p2 << 12) | (k1 << 8);
        }
        int rem = mask & ~(1 << (p1 - 2));
        int top3 = TOP5_PACKED[rem] >>> 8;
        return (CAT_ONE_PAIR << 20) | (p1 << 16) | (top3 << 4);
    }

    private static EvaluatedHand toEvaluatedHand(int score, List<String> fiveCards) {
        int catIdx = score >>> 20;
        HandCategory category = HandCategory.values()[catIdx];
        int t0 = (score >>> 16) & 0xF;
        int t1 = (score >>> 12) & 0xF;
        int t2 = (score >>> 8) & 0xF;
        int t3 = (score >>> 4) & 0xF;
        int t4 = score & 0xF;
        List<Integer> tiebreakers = switch (category) {
            case ROYAL_FLUSH, STRAIGHT_FLUSH, STRAIGHT -> List.of(t0);
            case FOUR_OF_A_KIND, FULL_HOUSE -> List.of(t0, t1);
            case THREE_OF_A_KIND, TWO_PAIR -> List.of(t0, t1, t2);
            case ONE_PAIR -> List.of(t0, t1, t2, t3);
            case FLUSH, HIGH_CARD -> List.of(t0, t1, t2, t3, t4);
        };
        return new EvaluatedHand(category, tiebreakers, fiveCards);
    }

    public EvaluatedHand evaluateBest(List<String> cards) {
        if (cards == null || cards.size() < 5) {
            throw new IllegalArgumentException("至少需要 5 张牌才能评估德州成牌");
        }
        int n = cards.size();
        if (n == 5) {
            return evaluateFive(cards);
        }
        int[] encoded = new int[n];
        for (int i = 0; i < n; i++) {
            encoded[i] = encodeCard(cards.get(i));
        }
        int bestScore = -1;
        int ba = 0, bb = 1, bc = 2, bd = 3, be = 4;
        for (int a = 0; a < n - 4; a++) {
            int ca = encoded[a];
            for (int b = a + 1; b < n - 3; b++) {
                int cb = encoded[b];
                for (int c = b + 1; c < n - 2; c++) {
                    int cc = encoded[c];
                    for (int d = c + 1; d < n - 1; d++) {
                        int cd = encoded[d];
                        for (int e = d + 1; e < n; e++) {
                            int score = evaluateScore5(ca, cb, cc, cd, encoded[e]);
                            if (score > bestScore) {
                                bestScore = score;
                                ba = a; bb = b; bc = c; bd = d; be = e;
                            }
                        }
                    }
                }
            }
        }
        return toEvaluatedHand(bestScore, List.of(
                cards.get(ba), cards.get(bb), cards.get(bc), cards.get(bd), cards.get(be)));
    }

    public EvaluatedHand evaluateFive(List<String> fiveCards) {
        if (fiveCards == null || fiveCards.size() != 5) {
            throw new IllegalArgumentException("evaluateFive 需要 5 张牌");
        }
        int score = evaluateScore5(
                encodeCard(fiveCards.get(0)),
                encodeCard(fiveCards.get(1)),
                encodeCard(fiveCards.get(2)),
                encodeCard(fiveCards.get(3)),
                encodeCard(fiveCards.get(4)));
        return toEvaluatedHand(score, List.copyOf(fiveCards));
    }

    public int rankValue(String card) {
        if (card == null || card.length() < 2) {
            throw new IllegalArgumentException("无效牌面: " + card);
        }
        return parseRankFast(card);
    }

    public char suitOf(String card) {
        if (card == null || card.length() < 2) {
            throw new IllegalArgumentException("无效牌面: " + card);
        }
        return card.charAt(0);
    }
}
