package com.wz.mahjong;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 推倒胡机器人策略（零作弊、仅使用公开可见信息）：
 * <ul>
 *   <li><b>EASY</b>：新手模式，基础自摸/点炮胡，不主动碰杠，默认快速出牌。</li>
 *   <li><b>NORMAL</b>：标准模式，基于向听数、基础听牌与安全碰杠决策。</li>
 *   <li><b>HARD</b>：大师模式，综合精确向听数（含七对）、可见牌池活牌统计（有效进张/死听规避）、
 *       番型期望（清一色/七对/碰碰胡/门前清）、严格碰杠门控与中后期防守（现物/绝张/清一色警戒），
 *       并结合 AI 人设风格（CONSERVATIVE / NORMAL / BOLD）微调攻守倾向。</li>
 * </ul>
 */
public final class MahjongBot {

    private MahjongBot() {
    }

    public static TurnDecision decideTurn(MahjongGameState state, int seat) {
        String level = state.easyBots() ? "EASY" : "HARD";
        return decideTurn(state, seat, level, "NORMAL");
    }

    public static TurnDecision decideTurn(MahjongGameState state, int seat, String levelRaw, String styleRaw) {
        if (state.canZimo(seat)) {
            return new TurnDecision("ZIMO", -1);
        }
        String level = normalizeLevel(levelRaw, state.easyBots());
        if ("EASY".equals(level)) {
            return new TurnDecision("DISCARD", state.firstAutoDiscardTile(seat));
        }
        if ("NORMAL".equals(level)) {
            return decideTurnNormal(state, seat);
        }
        return decideTurnHard(state, seat, normalizeStyle(styleRaw));
    }

    public static String decideClaim(MahjongGameState state, int seat, Set<String> allowed) {
        String level = state.easyBots() ? "EASY" : "HARD";
        return decideClaim(state, seat, allowed, level, "NORMAL");
    }

    public static String decideClaim(MahjongGameState state, int seat, Set<String> allowed,
                                     String levelRaw, String styleRaw) {
        if (allowed.contains("HU")) {
            return "HU";
        }
        String level = normalizeLevel(levelRaw, state.easyBots());
        if ("EASY".equals(level)) {
            return "PASS";
        }
        if ("NORMAL".equals(level)) {
            return decideClaimNormal(state, seat, allowed);
        }
        return decideClaimHard(state, seat, allowed, normalizeStyle(styleRaw));
    }

    // ---------- NORMAL 难度 ----------

    private static TurnDecision decideTurnNormal(MahjongGameState state, int seat) {
        int[] hand = state.handCounts(seat);
        List<MahjongMeld> melds = state.meldsOf(seat);
        List<Integer> kongs = state.legalTurnKongs(seat);
        if (!kongs.isEmpty()) {
            int bestNoKongSh = bestDiscardShanten(hand, melds.size());
            for (int k : kongs) {
                if (isSafeTurnKong(hand, melds, k, bestNoKongSh)) {
                    return new TurnDecision("KONG", k);
                }
            }
        }

        int bestDiscard = -1;
        int bestShanten = Integer.MAX_VALUE;
        int bestTing = -1;
        int bestScore = Integer.MIN_VALUE;

        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (hand[t] <= 0) {
                continue;
            }
            hand[t]--;
            int sh = shanten(hand, melds.size());
            int tingCount = sh == 0 ? MahjongRules.tingCount(hand, melds) : 0;
            int score = shapeScore(hand) + (t == state.lastDrawnTileOrMinusOne() ? 0 : 1);
            hand[t]++;

            if (sh < bestShanten
                    || (sh == bestShanten && tingCount > bestTing)
                    || (sh == bestShanten && tingCount == bestTing && score > bestScore)) {
                bestShanten = sh;
                bestTing = tingCount;
                bestScore = score;
                bestDiscard = t;
            }
        }
        if (bestDiscard < 0) {
            bestDiscard = firstOwnedTile(hand);
        }
        return new TurnDecision("DISCARD", bestDiscard);
    }

    private static String decideClaimNormal(MahjongGameState state, int seat, Set<String> allowed) {
        int[] hand = state.handCounts(seat);
        List<MahjongMeld> melds = state.meldsOf(seat);
        Integer tile = state.lastDiscardTile();
        if (tile == null) {
            return "PASS";
        }
        if (allowed.contains("KONG")) {
            if (!(melds.isEmpty() && countPairs(hand) >= 5)) {
                int beforeSh = shanten(hand, melds.size());
                hand[tile] -= 3;
                int afterSh = shanten(hand, melds.size() + 1);
                hand[tile] += 3;
                if (afterSh <= beforeSh) {
                    return "KONG";
                }
            }
        }
        if (allowed.contains("PONG")) {
            if (melds.isEmpty() && countPairs(hand) >= 5) {
                return "PASS";
            }
            int beforeSh = shanten(hand, melds.size());
            hand[tile] -= 2;
            int afterSh = bestDiscardShanten(hand, melds.size() + 1);
            hand[tile] += 2;
            if (afterSh < beforeSh) {
                return "PONG";
            }
        }
        return "PASS";
    }

    // ---------- HARD 难度（向听数 + 活牌进张 + 番型引导 + 防守） ----------

    private static TurnDecision decideTurnHard(MahjongGameState state, int seat, String style) {
        int[] hand = state.handCounts(seat);
        List<MahjongMeld> melds = state.meldsOf(seat);
        int[] live = remainingLiveTiles(state, seat);

        List<Integer> kongs = state.legalTurnKongs(seat);
        if (!kongs.isEmpty()) {
            int bestNoKongSh = bestDiscardShanten(hand, melds.size());
            for (int k : kongs) {
                if (shouldTurnKongHard(state, seat, hand, melds, live, k, bestNoKongSh, style)) {
                    return new TurnDecision("KONG", k);
                }
            }
        }

        int bestDiscard = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        int meldCount = melds.size();

        for (int d = 0; d < MahjongTile.TYPE_COUNT; d++) {
            if (hand[d] <= 0) {
                continue;
            }
            hand[d]--;
            int sh = shanten(hand, meldCount);
            int liveWaits = 0;
            double offensiveScore;

            if (sh == 0) {
                List<Integer> waits = MahjongRules.tingTiles(hand, melds);
                double waitValue = 0.0;
                for (int w : waits) {
                    int avail = live[w];
                    if (avail <= 0) {
                        continue;
                    }
                    liveWaits += avail;
                    hand[w]++;
                    MahjongRules.WinEvaluation eval = MahjongRules.evaluateWin(hand, melds, false, false, 1, 0);
                    hand[w]--;
                    waitValue += avail * (18.0 + eval.multiplier() * 10.0);
                }
                if (liveWaits > 0) {
                    offensiveScore = 1_000_000.0 + waitValue * 18.0 + liveWaits * 65.0 + shapeScore(hand) * 0.5;
                } else {
                    // 死听（全部听牌已见 4 张）略低于有活进张的 1 向听，主动拆听转张；但高于 2 向听
                    offensiveScore = 885_000.0 + shapeScore(hand);
                }
            } else {
                int liveUkeire = computeLiveUkeire(hand, meldCount, sh, live);
                double lookaheadBonus = sh == 1
                        ? computeOneShantenQuality(hand, melds, live)
                        : 0.0;
                double yakuBonus = yakuPotential(hand, melds, state.wallRemaining(), style);
                // 每 1 向听权值 100,000，确保绝不因高向听数的宽泛进张而倒退向听数；
                // 同向听数内由活牌有效进张、一向听两步好形听牌质量、番型潜力与安全度精准分出高下
                offensiveScore = (10 - sh) * 100_000.0
                        + liveUkeire * 65.0
                        + lookaheadBonus
                        + yakuBonus
                        + shapeScore(hand) * 2.0;
            }

            double danger = discardDangerPenalty(d, state, seat, live, sh, liveWaits, style);
            double total = offensiveScore - danger + (d == state.lastDrawnTileOrMinusOne() ? 0.0 : 0.25);
            hand[d]++;

            if (total > bestScore) {
                bestScore = total;
                bestDiscard = d;
            }
        }

        if (bestDiscard < 0) {
            bestDiscard = firstOwnedTile(hand);
        }
        return new TurnDecision("DISCARD", bestDiscard);
    }

    private static String decideClaimHard(MahjongGameState state, int seat, Set<String> allowed, String style) {
        Integer tile = state.lastDiscardTile();
        if (tile == null) {
            return "PASS";
        }
        int[] hand = state.handCounts(seat);
        List<MahjongMeld> melds = state.meldsOf(seat);
        int[] live = remainingLiveTiles(state, seat);
        int meldCount = melds.size();
        int pairs = countPairs(hand);

        // 手握 >=5 对且未副露时严守七对/豪华七对路线，不轻易碰杠拆掉
        if (melds.isEmpty() && pairs >= 5) {
            return "PASS";
        }

        int beforeSh = shanten(hand, meldCount);

        if (allowed.contains("KONG")) {
            hand[tile] -= 3;
            int afterSh = shanten(hand, meldCount + 1);
            hand[tile] += 3;
            boolean okWall = state.wallRemaining() >= 14 || afterSh == 0;
            boolean keepsPureSuit = !isPursuingOtherSuitFlush(hand, melds, tile);
            if (afterSh <= beforeSh && okWall && keepsPureSuit) {
                return "KONG";
            }
        }

        if (allowed.contains("PONG")) {
            int beforeUkeire = beforeSh == 0
                    ? totalLiveTingWaits(hand, melds, live)
                    : computeLiveUkeire(hand, meldCount, beforeSh, live);

            List<MahjongMeld> simulatedMelds = new java.util.ArrayList<>(melds);
            simulatedMelds.add(new MahjongMeld("PONG", tile, state.lastDiscardSeat() == null ? 0 : state.lastDiscardSeat()));

            hand[tile] -= 2;
            int bestAfterSh = Integer.MAX_VALUE;
            int bestAfterLiveWaits = 0;
            int bestAfterUkeire = 0;
            double bestAfterWaitVal = 0.0;

            for (int d = 0; d < MahjongTile.TYPE_COUNT; d++) {
                if (hand[d] <= 0) {
                    continue;
                }
                hand[d]--;
                int sh = shanten(hand, meldCount + 1);
                if (sh < bestAfterSh) {
                    bestAfterSh = sh;
                    bestAfterLiveWaits = 0;
                    bestAfterUkeire = 0;
                    bestAfterWaitVal = 0.0;
                }
                if (sh == bestAfterSh) {
                    if (sh == 0) {
                        int lw = 0;
                        double wv = 0.0;
                        for (int w : MahjongRules.tingTiles(hand, simulatedMelds)) {
                            int avail = live[w];
                            if (avail > 0) {
                                lw += avail;
                                hand[w]++;
                                MahjongRules.WinEvaluation ev = MahjongRules.evaluateWin(hand, simulatedMelds, false, false, 1, 0);
                                hand[w]--;
                                wv += avail * (18.0 + ev.multiplier() * 10.0);
                            }
                        }
                        if (wv > bestAfterWaitVal) {
                            bestAfterWaitVal = wv;
                            bestAfterLiveWaits = lw;
                        }
                    } else {
                        int uk = computeLiveUkeire(hand, meldCount + 1, sh, live);
                        if (uk > bestAfterUkeire) {
                            bestAfterUkeire = uk;
                        }
                    }
                }
                hand[d]++;
            }
            hand[tile] += 2;

            // 碰完倒退或进入 0 活张死听一律拒绝
            if (bestAfterSh > beforeSh) {
                return "PASS";
            }
            if (bestAfterSh == 0 && bestAfterLiveWaits <= 0) {
                return "PASS";
            }
            // 若原本正在做单花色清一色，不碰异花色牌破坏清一色
            if (isPursuingOtherSuitFlush(hand, melds, tile) && bestAfterSh > 0) {
                return "PASS";
            }

            // 情况 1：碰完直接听牌且有活张
            if (bestAfterSh == 0) {
                if (beforeSh >= 1) {
                    // 仅当早巡门清原本进张极佳而碰完只剩 1 张死窄听牌时才保留门清，否则果断抢听提速争自摸
                    if (melds.isEmpty() && state.wallRemaining() >= 34
                            && bestAfterLiveWaits <= 1 && beforeUkeire >= 22 && !"BOLD".equals(style)) {
                        return "PASS";
                    }
                    return "PONG";
                }
                // 原本已听牌，仅当碰后期望胡牌价值明显提升时才碰（如转碰碰胡/清一色或活张大幅增加）
                double beforeWaitVal = totalWaitValue(hand, melds, live);
                return bestAfterWaitVal > beforeWaitVal * 1.25 ? "PONG" : "PASS";
            }

            // 情况 2：碰完推进向听数（sh 严格下降）
            if (bestAfterSh < beforeSh) {
                boolean alreadyOpen = !melds.isEmpty();
                if (alreadyOpen) {
                    return "PONG";
                }
                int tileSuit = MahjongTile.suitOf(tile);
                int dominantSuitTiles = suitCount(hand, tileSuit);
                boolean flushPush = dominantSuitTiles >= 9;
                boolean allPongsPush = pairs + countTriplets(hand) >= 4;
                if (flushPush || allPongsPush) {
                    return "PONG";
                }
                // 108 张推倒胡开局牌墙仅 55 张，抢听速度直接决定自摸与胡牌权：
                // 只要碰后活牌有效进张不低于门槛（避免碰成死窄形），果断提速推进向听
                int minUkeire = "CONSERVATIVE".equals(style) ? 8 : "BOLD".equals(style) ? 4 : 6;
                if (bestAfterUkeire >= minUkeire) {
                    return "PONG";
                }
            }
        }

        return "PASS";
    }

    private static boolean shouldTurnKongHard(MahjongGameState state, int seat, int[] hand,
                                              List<MahjongMeld> melds, int[] live,
                                              int kongTile, int bestNoKongSh, String style) {
        if (melds.isEmpty() && hand[kongTile] == 4 && countPairs(hand) >= 5) {
            return false;
        }
        if (!isSafeTurnKong(hand, melds, kongTile, bestNoKongSh)) {
            return false;
        }
        // 加杠时避免在晚巡且自己远未听牌时随意亮出危险牌（虽无抢杠规则，但保留灵活性）
        if (hand[kongTile] < 4 && bestNoKongSh >= 2 && state.wallRemaining() <= 16 && "CONSERVATIVE".equals(style)) {
            return false;
        }
        // 暗杠若当前已听牌，确认暗杠后不会变成死听
        if (bestNoKongSh == 0 && hand[kongTile] == 4) {
            hand[kongTile] -= 4;
            List<MahjongMeld> nextMelds = new java.util.ArrayList<>(melds);
            nextMelds.add(new MahjongMeld("CONCEALED_KONG", kongTile, seat));
            int liveWaits = totalLiveTingWaits(hand, nextMelds, live);
            hand[kongTile] += 4;
            return liveWaits > 0;
        }
        return true;
    }

    private static boolean isSafeTurnKong(int[] hand, List<MahjongMeld> melds, int kongTile, int bestNoKongSh) {
        int afterSh;
        if (hand[kongTile] == 4) {
            hand[kongTile] -= 4;
            afterSh = shanten(hand, melds.size() + 1);
            hand[kongTile] += 4;
        } else if (hand[kongTile] >= 1) {
            hand[kongTile] -= 1;
            afterSh = shanten(hand, melds.size());
            hand[kongTile] += 1;
        } else {
            return false;
        }
        return afterSh <= bestNoKongSh;
    }

    // ---------- 精确向听数计算（标准胡 + 七对） ----------

    /**
     * 计算当前手牌（13 张或 14 张等价手牌）的最小向听数：
     * -1 表示已胡牌，0 表示听牌，1 表示一听，依此类推。
     */
    static int shanten(int[] counts, int meldCount) {
        int std = standardShanten(counts, meldCount);
        if (meldCount == 0) {
            int sp = sevenPairsShanten(counts);
            return Math.min(std, sp);
        }
        return std;
    }

    static int sevenPairsShanten(int[] counts) {
        int pairs = 0;
        for (int c : counts) {
            pairs += c / 2;
        }
        return 6 - pairs;
    }

    static int standardShanten(int[] counts, int fixedMelds) {
        int[] noHead0 = new int[5], withHead0 = new int[5];
        int[] noHead1 = new int[5], withHead1 = new int[5];
        int[] noHead2 = new int[5], withHead2 = new int[5];

        computeSuitBest(counts, 0, noHead0, withHead0);
        computeSuitBest(counts, 9, noHead1, withHead1);
        computeSuitBest(counts, 18, noHead2, withHead2);

        int maxValue = 2 * fixedMelds;
        int maxAddMelds = Math.max(0, 4 - fixedMelds);

        // 4 种将牌归属：-1 无将牌，0/1/2 将牌分别在万/条/筒
        for (int headSuit = -1; headSuit <= 2; headSuit++) {
            int[] s0 = headSuit == 0 ? withHead0 : noHead0;
            int[] s1 = headSuit == 1 ? withHead1 : noHead1;
            int[] s2 = headSuit == 2 ? withHead2 : noHead2;
            int headBonus = headSuit >= 0 ? 1 : 0;

            for (int m0 = 0; m0 <= maxAddMelds; m0++) {
                int t0 = s0[m0];
                if (t0 < 0) continue;
                for (int m1 = 0; m0 + m1 <= maxAddMelds; m1++) {
                    int t1 = s1[m1];
                    if (t1 < 0) continue;
                    for (int m2 = 0; m0 + m1 + m2 <= maxAddMelds; m2++) {
                        int t2 = s2[m2];
                        if (t2 < 0) continue;
                        int totalMelds = fixedMelds + m0 + m1 + m2;
                        int usedTaatsu = Math.min(4 - totalMelds, t0 + t1 + t2);
                        int value = 2 * totalMelds + usedTaatsu + headBonus;
                        if (value > maxValue) {
                            maxValue = value;
                        }
                    }
                }
            }
        }
        return 8 - maxValue;
    }

    private static void computeSuitBest(int[] counts, int offset, int[] noHead, int[] withHead) {
        Arrays.fill(noHead, -1);
        Arrays.fill(withHead, -1);
        int[] suit = new int[9];
        int sum = 0;
        for (int i = 0; i < 9; i++) {
            suit[i] = counts[offset + i];
            sum += suit[i];
        }
        if (sum == 0) {
            noHead[0] = 0;
            return;
        }
        extractMelds(suit, 0, 0, noHead);
        for (int i = 0; i < 9; i++) {
            if (suit[i] >= 2) {
                suit[i] -= 2;
                extractMelds(suit, 0, 0, withHead);
                suit[i] += 2;
            }
        }
    }

    private static void extractMelds(int[] s, int idx, int melds, int[] bestTaatsu) {
        while (idx < 9 && s[idx] == 0) {
            idx++;
        }
        if (idx == 9) {
            int t = maxTaatsu(s, 0);
            if (t > bestTaatsu[melds]) {
                bestTaatsu[melds] = t;
            }
            return;
        }
        if (melds < 4) {
            if (s[idx] >= 3) {
                s[idx] -= 3;
                extractMelds(s, idx, melds + 1, bestTaatsu);
                s[idx] += 3;
            }
            if (idx <= 6 && s[idx] >= 1 && s[idx + 1] >= 1 && s[idx + 2] >= 1) {
                s[idx]--;
                s[idx + 1]--;
                s[idx + 2]--;
                extractMelds(s, idx, melds + 1, bestTaatsu);
                s[idx]++;
                s[idx + 1]++;
                s[idx + 2]++;
            }
        }
        extractMelds(s, idx + 1, melds, bestTaatsu);
    }

    /**
     * 剩余单花色牌的最大搭子数：最左非零位若 >=2 直接拆对子数学最优，避免无效分支。
     */
    private static int maxTaatsu(int[] s, int idx) {
        while (idx < 9 && s[idx] == 0) {
            idx++;
        }
        if (idx == 9) {
            return 0;
        }
        if (s[idx] >= 2) {
            s[idx] -= 2;
            int v = 1 + maxTaatsu(s, idx);
            s[idx] += 2;
            return v;
        }
        int best = 0;
        boolean matched = false;
        if (idx <= 7 && s[idx + 1] >= 1) {
            matched = true;
            s[idx]--;
            s[idx + 1]--;
            best = Math.max(best, 1 + maxTaatsu(s, idx + 1));
            s[idx]++;
            s[idx + 1]++;
        }
        if (idx <= 6 && s[idx + 2] >= 1) {
            matched = true;
            s[idx]--;
            s[idx + 2]--;
            best = Math.max(best, 1 + maxTaatsu(s, idx + 1));
            s[idx]++;
            s[idx + 2]++;
        }
        if (!matched || (idx <= 6 && s[idx + 1] >= 1 && s[idx + 2] >= 1)) {
            best = Math.max(best, maxTaatsu(s, idx + 1));
        }
        return best;
    }

    // ---------- 活牌统计、有效进张、番型潜力与防守评估 ----------

    /**
     * 仅基于公开可见信息（己方手牌 + 四家弃牌 + 四家副露）计算各牌种剩余未见张数。
     */
    static int[] remainingLiveTiles(MahjongGameState state, int seat) {
        int[] live = new int[MahjongTile.TYPE_COUNT];
        Arrays.fill(live, 4);
        int[] own = state.handCounts(seat);
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            live[t] -= own[t];
        }
        for (int s = 0; s < MahjongGameState.SEAT_COUNT; s++) {
            for (int discarded : state.discardsOf(s)) {
                if (discarded >= 0 && discarded < MahjongTile.TYPE_COUNT) {
                    live[discarded]--;
                }
            }
            for (MahjongMeld meld : state.meldsOf(s)) {
                int mt = meld.tile();
                if (mt >= 0 && mt < MahjongTile.TYPE_COUNT) {
                    int used = "PONG".equals(meld.type()) ? 3 : 4;
                    live[mt] -= used;
                }
            }
        }
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (live[t] < 0) {
                live[t] = 0;
            }
        }
        return live;
    }

    private static int computeLiveUkeire(int[] counts13, int meldCount, int currentShanten, int[] live) {
        int total = 0;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            int avail = live[t];
            if (avail <= 0 || counts13[t] >= 4) {
                continue;
            }
            counts13[t]++;
            if (shanten(counts13, meldCount) < currentShanten) {
                total += avail;
            }
            counts13[t]--;
        }
        return total;
    }

    /**
     * 一向听两步前瞻（好形一听评估）：对每个能进听的活牌 t，估算进听后最佳切牌所能获得的活听张数与番数期望，
     * 优先保留双面/多面听牌形，显著提升听牌后的自摸率与番分期望。
     */
    private static double computeOneShantenQuality(int[] counts13, List<MahjongMeld> melds, int[] live) {
        int meldCount = melds.size();
        double totalQuality = 0.0;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            int avail = live[t];
            if (avail <= 0 || counts13[t] >= 4) {
                continue;
            }
            counts13[t]++;
            if (shanten(counts13, meldCount) == 0) {
                int bestNextWaits = 0;
                for (int d = 0; d < MahjongTile.TYPE_COUNT; d++) {
                    if (counts13[d] <= 0 || d == t) {
                        continue;
                    }
                    counts13[d]--;
                    int lw = 0;
                    for (int w : MahjongRules.tingTiles(counts13, melds)) {
                        int rem = live[w] - (w == t ? 1 : 0);
                        if (rem > 0) {
                            lw += rem;
                        }
                    }
                    counts13[d]++;
                    if (lw > bestNextWaits) {
                        bestNextWaits = lw;
                    }
                }
                totalQuality += avail * bestNextWaits * 4.5;
            }
            counts13[t]--;
        }
        return totalQuality;
    }

    private static int totalLiveTingWaits(int[] counts13, List<MahjongMeld> melds, int[] live) {
        int total = 0;
        for (int w : MahjongRules.tingTiles(counts13, melds)) {
            total += live[w];
        }
        return total;
    }

    private static double totalWaitValue(int[] counts13, List<MahjongMeld> melds, int[] live) {
        double value = 0.0;
        for (int w : MahjongRules.tingTiles(counts13, melds)) {
            int avail = live[w];
            if (avail <= 0) continue;
            counts13[w]++;
            MahjongRules.WinEvaluation ev = MahjongRules.evaluateWin(counts13, melds, false, false, 1, 0);
            counts13[w]--;
            value += avail * (18.0 + ev.multiplier() * 10.0);
        }
        return value;
    }

    private static double yakuPotential(int[] hand, List<MahjongMeld> melds, int wallRemaining, String style) {
        double bonus = 0.0;
        double styleScale = "BOLD".equals(style) ? 1.25 : "CONSERVATIVE".equals(style) ? 0.85 : 1.0;

        // 1. 清一色潜力（+3 番 = 8×）：若副露无冲突且某花色总张数 >= 10，强烈引导清一色
        int meldSuit = commonMeldSuit(melds);
        if (meldSuit != -2) {
            int bestSuit = -1;
            int bestSuitTotal = 0;
            for (int s = 0; s < 3; s++) {
                if (meldSuit >= 0 && meldSuit != s) {
                    continue;
                }
                int total = suitCount(hand, s) + melds.size() * 3;
                if (total > bestSuitTotal) {
                    bestSuitTotal = total;
                    bestSuit = s;
                }
            }
            if (bestSuit >= 0 && bestSuitTotal >= 11) {
                int offSuitTiles = 13 - bestSuitTotal;
                bonus += (bestSuitTotal - 10) * 1_800.0 - offSuitTiles * 1_600.0;
            } else if (bestSuit >= 0 && bestSuitTotal == 10 && wallRemaining >= 16) {
                int offSuitTiles = 13 - bestSuitTotal;
                bonus += 480.0 - offSuitTiles * 220.0;
            } else if (bestSuit >= 0 && bestSuitTotal == 9 && wallRemaining >= 30) {
                bonus += 120.0;
            }
        }

        // 2. 七对 / 豪华七对潜力（+2 / +3 番）
        if (melds.isEmpty()) {
            int pairs = countPairs(hand);
            if (pairs >= 5) {
                bonus += (pairs - 4) * 320.0;
                for (int c : hand) {
                    if (c == 4) {
                        bonus += 180.0;
                    }
                }
            }
        }

        // 3. 碰碰胡潜力（+2 番）
        int pairOrTriple = countPairs(hand) + countTriplets(hand) + melds.size();
        if (pairOrTriple >= 5) {
            bonus += (pairOrTriple - 4) * 120.0;
        }

        return bonus * styleScale;
    }

    private static double discardDangerPenalty(int tile, MahjongGameState state, int seat, int[] live,
                                               int myShanten, int myLiveWaits, String style) {
        int wall = state.wallRemaining();
        int suit = MahjongTile.suitOf(tile);
        int rank = MahjongTile.rankOf(tile);

        double rankFactor = (rank == 1 || rank == 9) ? 0.55
                : (rank == 2 || rank == 8) ? 0.85
                : (rank == 3 || rank == 7) ? 1.05 : 1.25;
        double liveFactor = live[tile] == 0 ? 0.22 : live[tile] == 1 ? 0.60 : 1.0;

        double rawDanger = 0.0;
        boolean extremeOppThreat = false;

        for (int opp = 0; opp < MahjongGameState.SEAT_COUNT; opp++) {
            if (opp == seat) {
                continue;
            }
            List<Integer> oppDiscards = state.discardsOf(opp);
            // 现物：该对手已打出过同牌，点炮风险极低
            if (oppDiscards.contains(tile)) {
                continue;
            }
            List<MahjongMeld> oppMelds = state.meldsOf(opp);
            int meldCount = oppMelds.size();
            if (meldCount >= 3) {
                extremeOppThreat = true;
            }

            double oppThreat;
            if (meldCount >= 3) {
                oppThreat = 34.0;
            } else if (meldCount == 2) {
                oppThreat = wall <= 22 ? 22.0 : 12.0;
            } else if (wall <= 14) {
                oppThreat = 16.0;
            } else if (wall <= 28 || meldCount == 1) {
                oppThreat = 5.0;
            } else {
                oppThreat = 1.5;
            }

            // 单花色清一色警戒：对手 >=2 副露全为同一花色且极少舍该花色牌
            if (meldCount >= 2) {
                int oppFlushSuit = commonMeldSuit(oppMelds);
                if (oppFlushSuit == suit) {
                    long discardsInSuit = oppDiscards.stream()
                            .filter(t -> MahjongTile.suitOf(t) == oppFlushSuit)
                            .count();
                    if (discardsInSuit <= 2) {
                        oppThreat *= 3.0;
                        extremeOppThreat = true;
                    }
                }
            }

            rawDanger += oppThreat * rankFactor * liveFactor;
        }

        // 108 张推倒胡开局牌墙仅 55 张：早中盘严守同向听内安全微调，绝不轻易退向听放弃自摸权；
        // 仅在末巡（余墙 <=14 且己方 >=2 向听，面临 3 副露或清一色大番威慑）果断切安全现物止损。
        double styleMult = "CONSERVATIVE".equals(style) ? 1.45 : "BOLD".equals(style) ? 0.65 : 1.0;
        double phaseMult;
        if (myShanten == 0 && myLiveWaits > 0) {
            phaseMult = 2.0;
        } else if (myShanten == 1) {
            phaseMult = wall <= 12 ? 7.0 : wall <= 24 ? 2.5 : 1.0;
        } else {
            if (wall <= 14 && extremeOppThreat) {
                phaseMult = 2_400.0;
            } else if (wall <= 12) {
                phaseMult = 35.0;
            } else {
                phaseMult = 2.5;
            }
        }
        return rawDanger * phaseMult * styleMult;
    }

    private static boolean isPursuingOtherSuitFlush(int[] hand, List<MahjongMeld> melds, int tile) {
        int meldSuit = commonMeldSuit(melds);
        if (meldSuit == -2) {
            return false;
        }
        int tileSuit = MahjongTile.suitOf(tile);
        if (meldSuit >= 0) {
            return meldSuit != tileSuit && suitCount(hand, meldSuit) + melds.size() * 3 >= 9;
        }
        for (int s = 0; s < 3; s++) {
            if (s != tileSuit && suitCount(hand, s) >= 10) {
                return true;
            }
        }
        return false;
    }

    /**
     * -1 表示无副露，0/1/2 表示全部副露同一花色，-2 表示副露包含多个花色。
     */
    private static int commonMeldSuit(List<MahjongMeld> melds) {
        if (melds == null || melds.isEmpty()) {
            return -1;
        }
        int suit = -1;
        for (MahjongMeld m : melds) {
            int s = MahjongTile.suitOf(m.tile());
            if (suit == -1) {
                suit = s;
            } else if (suit != s) {
                return -2;
            }
        }
        return suit;
    }

    private static int bestDiscardShanten(int[] hand14, int meldCount) {
        int best = Integer.MAX_VALUE;
        for (int d = 0; d < MahjongTile.TYPE_COUNT; d++) {
            if (hand14[d] <= 0) {
                continue;
            }
            hand14[d]--;
            int sh = shanten(hand14, meldCount);
            hand14[d]++;
            if (sh < best) {
                best = sh;
            }
        }
        return best == Integer.MAX_VALUE ? 8 : best;
    }

    private static int suitCount(int[] counts, int suit) {
        int offset = suit * 9;
        int sum = 0;
        for (int i = 0; i < 9; i++) {
            sum += counts[offset + i];
        }
        return sum;
    }

    private static int countPairs(int[] counts) {
        int pairs = 0;
        for (int c : counts) {
            pairs += c / 2;
        }
        return pairs;
    }

    private static int countTriplets(int[] counts) {
        int triples = 0;
        for (int c : counts) {
            if (c >= 3) {
                triples++;
            }
        }
        return triples;
    }

    private static int firstOwnedTile(int[] counts) {
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (counts[t] > 0) {
                return t;
            }
        }
        return -1;
    }

    private static String normalizeLevel(String raw, boolean easyOverride) {
        if (easyOverride) {
            return "EASY";
        }
        if (raw == null || raw.isBlank()) {
            return "HARD";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "EASY" -> "EASY";
            case "NORMAL" -> "NORMAL";
            default -> "HARD";
        };
    }

    private static String normalizeStyle(String raw) {
        if (raw == null || raw.isBlank()) {
            return "NORMAL";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "CONSERVATIVE" -> "CONSERVATIVE";
            case "BOLD" -> "BOLD";
            default -> "NORMAL";
        };
    }

    private static int shapeScore(int[] counts) {
        int score = 0;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            int c = counts[t];
            if (c == 0) {
                continue;
            }
            int rank = MahjongTile.rankOf(t);
            if (c >= 3) {
                score += 30;
            } else if (c == 2) {
                score += 13;
            }
            if (rank <= 8 && counts[t + 1] > 0) {
                score += 8;
            }
            if (rank <= 7 && counts[t + 2] > 0) {
                score += 4;
            }
            if ((rank == 1 || rank == 9) && c == 1) {
                score -= 3;
            }
        }
        return score;
    }

    public record TurnDecision(String action, int tile) {
    }
}
