package com.wz.baccarat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wz.score.game.rules.RoundRules;

import com.wz.common.crypto.ProvableRandom;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BaccaratEngineTest {
    @Test
    void appliesConfiguredRules() {
        var rules = RoundRules.builtIn(5).current("baccarat", 1000);
        ((ObjectNode) rules.values()).put("playerReturn", 1.75).put("pushOnTie", false);
        var win = engine.dealFromCards(List.of("S9", "D4", "HK", "C4", "S5", "H5"));
        assertEquals(17, engine.settleBet(BaccaratBetType.PLAYER, 10, win, rules).payoutAmount());
        var tie = engine.dealFromCards(List.of("S9", "D5", "HK", "C4", "S5", "H5"));
        assertEquals(0, engine.settleBet(BaccaratBetType.PLAYER, 10, tie, rules).payoutAmount());
    }


    private final BaccaratEngine engine = new BaccaratEngine();

    @Test
    void drawsSixCardsDeterministicallyAndEvaluatesPoints() {
        String seed = ProvableRandom.newServerSeed();
        List<String> draw1 = engine.drawSixCards(seed);
        List<String> draw2 = engine.drawSixCards(seed);

        assertEquals(6, draw1.size());
        assertEquals(draw1, draw2);

        assertEquals(1, engine.cardPoint("SA"));
        assertEquals(0, engine.cardPoint("H10"));
        assertEquals(0, engine.cardPoint("DQ"));
        assertEquals(9, engine.cardPoint("C9"));
        assertEquals(3, engine.handPoints(List.of("S6", "H7")));
    }

    @Test
    void standsOnNaturalEightOrNine() {
        // Player: S9 + HK = 9, Banker: D4 + C4 = 8 -> neither draws 3rd card
        BaccaratEngine.DealResult res = engine.dealFromCards(List.of("S9", "D4", "HK", "C4", "S5", "H5"));
        assertEquals(2, res.playerCards().size());
        assertEquals(2, res.bankerCards().size());
        assertEquals(9, res.playerPoints());
        assertEquals(8, res.bankerPoints());
        assertEquals("PLAYER", res.winner());
    }

    @Test
    void followsPlayerStandAndBankerConditionalDrawTableau() {
        // Player stands on 6 (S6 + HK), Banker has 5 (D2 + C3) -> Banker draws c4 (S3) to reach 8
        BaccaratEngine.DealResult pStand = engine.dealFromCards(List.of("S6", "D2", "HK", "C3", "S3", "H9"));
        assertEquals(2, pStand.playerCards().size());
        assertEquals(List.of("D2", "C3", "S3"), pStand.bankerCards());
        assertEquals(8, pStand.bankerPoints());
        assertEquals("BANKER", pStand.winner());

        // Banker init=3, Player draws 8 (S2+C2 -> S8 = 2): Banker MUST stand on 8
        BaccaratEngine.DealResult b3p8 = engine.dealFromCards(List.of("S2", "D3", "C2", "HK", "S8", "H5"));
        assertEquals(3, b3p8.playerCards().size());
        assertEquals(2, b3p8.bankerCards().size());
        assertEquals("BANKER", b3p8.winner());

        // Banker init=3, Player draws 7 -> Banker draws c5
        BaccaratEngine.DealResult b3p7 = engine.dealFromCards(List.of("S2", "D3", "C2", "HK", "S7", "H5"));
        assertEquals(3, b3p7.bankerCards().size());

        // Banker init=4: draws on p3 in 2..7, stands on p3=8
        assertEquals(3, engine.dealFromCards(List.of("S2", "D4", "C2", "HK", "S4", "H2")).bankerCards().size());
        assertEquals(2, engine.dealFromCards(List.of("S2", "D4", "C2", "HK", "S8", "H2")).bankerCards().size());

        // Banker init=5: draws on p3 in 4..7, stands on p3=3
        assertEquals(3, engine.dealFromCards(List.of("S2", "D5", "C2", "HK", "S6", "H2")).bankerCards().size());
        assertEquals(2, engine.dealFromCards(List.of("S2", "D5", "C2", "HK", "S3", "H2")).bankerCards().size());

        // Banker init=6: draws on p3 in {6,7}, stands on p3=5
        assertEquals(3, engine.dealFromCards(List.of("S2", "D6", "C2", "HK", "S7", "H2")).bankerCards().size());
        assertEquals(2, engine.dealFromCards(List.of("S2", "D6", "C2", "HK", "S5", "H2")).bankerCards().size());
    }

    @Test
    void settlesNoCommissionPayoutsAndPairs() {
        // Banker wins with 6 (Super 6): Player=S2+C3(5)+SA(6? wait let's give Player=4), Banker=D6+HK(6)
        // P: S2+C2=4 + H10=4, B: D6+HK=6 + wait B stood if 6? p3=0 so B init=6 stands -> B=6!
        BaccaratEngine.DealResult bankerSix = engine.dealFromCards(List.of("S2", "D6", "C2", "HK", "H10", "S9"));
        assertTrue(bankerSix.bankerSix());
        assertTrue(bankerSix.playerPair());
        assertFalse(bankerSix.bankerPair());
        assertEquals(150, engine.settleBet(BaccaratBetType.BANKER, 100, bankerSix).payoutAmount());
        assertEquals(0, engine.settleBet(BaccaratBetType.PLAYER, 100, bankerSix).payoutAmount());
        assertEquals(1200, engine.settleBet(BaccaratBetType.PLAYER_PAIR, 100, bankerSix).payoutAmount());

        // Tie pushes PLAYER/BANKER and pays TIE 1:8 (9x total)
        BaccaratEngine.DealResult tie = engine.dealFromCards(List.of("S8", "D8", "HK", "CK", "S2", "H2"));
        assertEquals("TIE", tie.winner());
        assertEquals(100, engine.settleBet(BaccaratBetType.PLAYER, 100, tie).payoutAmount());
        assertEquals(100, engine.settleBet(BaccaratBetType.BANKER, 100, tie).payoutAmount());
        assertEquals(900, engine.settleBet(BaccaratBetType.TIE, 100, tie).payoutAmount());

        // Normal Banker win pays 1:1 (200) and Banker Pair pays 1:11 (1200): Player=S5+C2 (7), Banker=D9+H9 (8)
        BaccaratEngine.DealResult bankerPairWin = engine.dealFromCards(List.of("S5", "D9", "C2", "H9", "S4", "C4"));
        assertEquals("BANKER", bankerPairWin.winner());
        assertFalse(bankerPairWin.bankerSix());
        assertTrue(bankerPairWin.bankerPair());
        assertEquals(200, engine.settleBet(BaccaratBetType.BANKER, 100, bankerPairWin).payoutAmount());
        assertEquals(1200, engine.settleBet(BaccaratBetType.BANKER_PAIR, 100, bankerPairWin).payoutAmount());
    }
}
