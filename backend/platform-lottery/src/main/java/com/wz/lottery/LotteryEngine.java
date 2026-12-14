package com.wz.lottery;

import com.wz.common.api.ErrorCode;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 幸运双色球规则引擎：号码校验、基于承诺种子的可验证开奖、奖项判定。
 */
@Component
public class LotteryEngine {

    public static final int RED_MIN = 1;
    public static final int RED_MAX = 33;
    public static final int RED_PICK = 6;
    public static final int BLUE_MIN = 1;
    public static final int BLUE_MAX = 16;
    public static final int UNIT_PRICE = 10;

    public List<Integer> validateAndNormalizeReds(List<Integer> reds) {
        if (reds == null || reds.size() != RED_PICK) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择 6 个不重复的红球（1~33）");
        }
        Set<Integer> unique = new HashSet<>();
        for (Integer ball : reds) {
            if (ball == null || ball < RED_MIN || ball > RED_MAX) {
                throw new BizException(ErrorCode.BAD_REQUEST, "红球号码必须在 1 到 33 之间");
            }
            if (!unique.add(ball)) {
                throw new BizException(ErrorCode.BAD_REQUEST, "红球号码不能重复");
            }
        }
        List<Integer> sorted = new ArrayList<>(unique);
        Collections.sort(sorted);
        return List.copyOf(sorted);
    }

    public int validateBlue(Integer blue) {
        if (blue == null || blue < BLUE_MIN || blue > BLUE_MAX) {
            throw new BizException(ErrorCode.BAD_REQUEST, "蓝球号码必须在 1 到 16 之间");
        }
        return blue;
    }

    public String formatReds(List<Integer> reds) {
        return reds.stream()
                .sorted()
                .map(n -> String.format("%02d", n))
                .collect(Collectors.joining(","));
    }

    public List<Integer> parseReds(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Integer::parseInt)
                .sorted()
                .toList();
    }

    public DrawResult drawWithSeed(String serverSeed, String issueNo) {
        List<Integer> pool = new ArrayList<>(RED_MAX);
        for (int n = RED_MIN; n <= RED_MAX; n++) {
            pool.add(n);
        }
        List<Integer> picked = new ArrayList<>(RED_PICK);
        for (int i = 0; i < RED_PICK; i++) {
            int offset = ProvableRandom.nextInt(serverSeed, "lottery:" + issueNo + ":red:" + i, RED_MAX - i);
            int swapIndex = i + offset;
            Collections.swap(pool, i, swapIndex);
            picked.add(pool.get(i));
        }
        Collections.sort(picked);
        int blue = ProvableRandom.nextInt(serverSeed, "lottery:" + issueNo + ":blue", BLUE_MAX) + 1;
        return new DrawResult(List.copyOf(picked), blue, serverSeed, ProvableRandom.commit(serverSeed));
    }

    public Evaluation evaluate(List<Integer> ticketReds, int ticketBlue,
                               List<Integer> drawReds, int drawBlue,
                               int betAmount, int maxPayout) {
        return evaluate(ticketReds, ticketBlue, drawReds, drawBlue, betAmount,
                com.wz.score.game.rules.RoundRules.builtIn(5).current("lottery", maxPayout));
    }

    public Evaluation evaluate(List<Integer> ticketReds, int ticketBlue, List<Integer> drawReds, int drawBlue,
                               int betAmount, com.wz.score.game.rules.RoundRules.Snapshot rules) {
        int maxPayout = rules.maxPayout();
        Set<Integer> drawSet = new HashSet<>(drawReds);
        int redHits = 0;
        for (Integer red : ticketReds) {
            if (drawSet.contains(red)) {
                redHits++;
            }
        }
        boolean blueHit = ticketBlue == drawBlue;
        LotteryPrizeTier tier = matchTier(redHits, blueHit);
        if (tier == null) {
            return new Evaluation(0, "未中奖", redHits, blueHit, 0);
        }
        long rawPayout = (long) betAmount * rules.multiplier("prizeMultipliers", tier);
        int capped = maxPayout > 0
                ? (int) Math.min(rawPayout, maxPayout)
                : (int) Math.min(rawPayout, Integer.MAX_VALUE);
        return new Evaluation(tier.level(), tier.label(), redHits, blueHit, capped);
    }

    private static LotteryPrizeTier matchTier(int redHits, boolean blueHit) {
        if (redHits == 6 && blueHit) {
            return LotteryPrizeTier.FIRST;
        }
        if (redHits == 6) {
            return LotteryPrizeTier.SECOND;
        }
        if (redHits == 5 && blueHit) {
            return LotteryPrizeTier.THIRD;
        }
        if (redHits == 5 || (redHits == 4 && blueHit)) {
            return LotteryPrizeTier.FOURTH;
        }
        if (redHits == 4 || (redHits == 3 && blueHit)) {
            return LotteryPrizeTier.FIFTH;
        }
        if (blueHit) {
            return LotteryPrizeTier.SIXTH;
        }
        return null;
    }

    public record DrawResult(List<Integer> redBalls, int blueBall, String serverSeed, String seedCommit) {
    }

    public record Evaluation(int prizeLevel, String prizeName, int redHits, boolean blueHit, int payoutAmount) {
    }
}
