package com.wz.roulette;

import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class RouletteEngineTest {
    @Test
    void appliesConfiguredRules() {
        assertEquals(50, engine.computePayout(RouletteBetType.STRAIGHT, 0, 0, 10, 1000, 5));
        assertEquals(0, engine.computePayout(RouletteBetType.STRAIGHT, 0, 1, 10, 1000, 5));
    }


    private final RouletteEngine engine = new RouletteEngine();

    @Test
    void wheelHas37UniquePocketsWithBalancedColors() {
        assertEquals(37, RouletteEngine.WHEEL_ORDER.size());
        assertEquals(37, new HashSet<>(RouletteEngine.WHEEL_ORDER).size());
        assertEquals("GREEN", engine.colorOf(0));

        long reds = RouletteEngine.WHEEL_ORDER.stream().filter(n -> "RED".equals(engine.colorOf(n))).count();
        long blacks = RouletteEngine.WHEEL_ORDER.stream().filter(n -> "BLACK".equals(engine.colorOf(n))).count();
        assertEquals(18, reds);
        assertEquals(18, blacks);
    }

    @Test
    void validatesBetTypesAndDrawsDeterministically() {
        var straight = engine.validateBet("STRAIGHT", 17);
        assertEquals("STRAIGHT:17", straight.betKey());
        assertEquals(17, straight.betNumber());

        var outside = engine.validateBet("red", 12);
        assertEquals("RED", outside.betKey());
        assertNull(outside.betNumber());

        assertThrows(BizException.class, () -> engine.validateBet("STRAIGHT", 37));
        assertThrows(BizException.class, () -> engine.validateBet("STRAIGHT", -1));
        assertThrows(BizException.class, () -> engine.validateBet("INVALID", null));

        String seed = ProvableRandom.newServerSeed();
        int n1 = engine.drawNumber(seed, "20261208-0001");
        int n2 = engine.drawNumber(seed, "20261208-0001");
        assertEquals(n1, n2);
        assertTrue(n1 >= 0 && n1 <= 36);
    }

    @Test
    void evaluatesZeroAndAllBetPayoutsWithCap() {
        // Zero loses all outside bets and wins STRAIGHT:0
        for (RouletteBetType type : RouletteBetType.values()) {
            if (type == RouletteBetType.STRAIGHT) {
                assertEquals(360, engine.computePayout(type, 0, 0, 10, 100_000));
                assertEquals(0, engine.computePayout(type, 7, 0, 10, 100_000));
            } else {
                assertEquals(0, engine.computePayout(type, null, 0, 10, 100_000));
            }
        }

        // 17 is BLACK, ODD, LOW, DOZEN_2
        assertEquals(20, engine.computePayout(RouletteBetType.BLACK, null, 17, 10, 100_000));
        assertEquals(0, engine.computePayout(RouletteBetType.RED, null, 17, 10, 100_000));
        assertEquals(20, engine.computePayout(RouletteBetType.ODD, null, 17, 10, 100_000));
        assertEquals(20, engine.computePayout(RouletteBetType.LOW, null, 17, 10, 100_000));
        assertEquals(30, engine.computePayout(RouletteBetType.DOZEN_2, null, 17, 10, 100_000));
        assertEquals(0, engine.computePayout(RouletteBetType.DOZEN_1, null, 17, 10, 100_000));

        // Max payout cap
        assertEquals(100_000, engine.computePayout(RouletteBetType.STRAIGHT, 17, 17, 5000, 100_000));
    }
}
