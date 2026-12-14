package com.wz.roulette;

import com.wz.common.api.ErrorCode;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 欧式单零轮盘引擎（0-36 共 37 格）：盘序、红黑配色、押注校验、可验证开奖与赔付计算。
 */
@Component
public class RouletteEngine {

    public static final int POCKET_COUNT = 37;
    public static final List<Integer> WHEEL_ORDER = List.of(
            0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10,
            5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26
    );
    public static final Set<Integer> RED_NUMBERS = Set.of(
            1, 3, 5, 7, 9, 12, 14, 16, 18,
            19, 21, 23, 25, 27, 30, 32, 34, 36
    );

    public String colorOf(int number) {
        if (number == 0) {
            return "GREEN";
        }
        return RED_NUMBERS.contains(number) ? "RED" : "BLACK";
    }

    public NormalizedBet validateBet(String betTypeRaw, Integer betNumber) {
        if (betTypeRaw == null || betTypeRaw.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择下注区域");
        }
        RouletteBetType type;
        try {
            type = RouletteBetType.valueOf(betTypeRaw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "不支持的下注类型: " + betTypeRaw);
        }

        if (type == RouletteBetType.STRAIGHT) {
            if (betNumber == null || betNumber < 0 || betNumber > 36) {
                throw new BizException(ErrorCode.BAD_REQUEST, "单号押注数字必须在 0 到 36 之间");
            }
            return new NormalizedBet(type, betNumber, "STRAIGHT:" + betNumber, "单号 " + betNumber);
        }
        return new NormalizedBet(type, null, type.name(), type.label());
    }

    public int drawNumber(String serverSeed, String roundNo) {
        return ProvableRandom.nextInt(serverSeed, "roulette:" + roundNo, POCKET_COUNT);
    }

    public boolean isWin(RouletteBetType type, Integer betNumber, int winningNumber) {
        if (type == RouletteBetType.STRAIGHT) {
            return betNumber != null && betNumber == winningNumber;
        }
        if (winningNumber == 0) {
            return false;
        }
        return switch (type) {
            case RED -> RED_NUMBERS.contains(winningNumber);
            case BLACK -> !RED_NUMBERS.contains(winningNumber);
            case ODD -> winningNumber % 2 == 1;
            case EVEN -> winningNumber % 2 == 0;
            case LOW -> winningNumber >= 1 && winningNumber <= 18;
            case HIGH -> winningNumber >= 19 && winningNumber <= 36;
            case DOZEN_1 -> winningNumber >= 1 && winningNumber <= 12;
            case DOZEN_2 -> winningNumber >= 13 && winningNumber <= 24;
            case DOZEN_3 -> winningNumber >= 25 && winningNumber <= 36;
            case STRAIGHT -> false;
        };
    }

    public int computePayout(RouletteBetType type, Integer betNumber,
                             int winningNumber, int betAmount, int maxPayout) {
        return computePayout(type, betNumber, winningNumber, betAmount, maxPayout, type.multiplier());
    }

    public int computePayout(RouletteBetType type, Integer betNumber,
                             int winningNumber, int betAmount, int maxPayout, int multiplier) {
        if (!isWin(type, betNumber, winningNumber)) {
            return 0;
        }
        long raw = (long) betAmount * multiplier;
        return maxPayout > 0
                ? (int) Math.min(raw, maxPayout)
                : (int) Math.min(raw, Integer.MAX_VALUE);
    }

    public record NormalizedBet(RouletteBetType type, Integer betNumber, String betKey, String displayLabel) {
    }
}
