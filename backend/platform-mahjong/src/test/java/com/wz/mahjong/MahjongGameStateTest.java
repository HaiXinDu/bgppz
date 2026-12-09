package com.wz.mahjong;

import com.wz.common.crypto.ProvableRandom;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MahjongGameStateTest {

    @Test
    void fourBotGameCompletesCleanlyAndConserves108Tiles() {
        String seed = ProvableRandom.newServerSeed();
        MahjongGameState state = MahjongGameState.deal(1001L, 1, 5, 100_000, 0, seed, 1000L);
        assertTrue(ProvableRandom.verify(state.serverSeed(), state.seedCommit()));

        // Initial 108 tiles: 14 + 13 + 13 + 13 + 55 wall = 108
        assertEquals(14, state.handSize(0));
        assertEquals(13, state.handSize(1));
        assertEquals(13, state.handSize(2));
        assertEquals(13, state.handSize(3));
        assertEquals(55, state.wallRemaining());

        long t = 2000L;
        int steps = 0;
        while (!"SETTLED".equals(state.phase()) && steps++ < 500) {
            if ("PLAYING".equals(state.phase())) {
                int seat = state.currentSeat();
                MahjongBot.TurnDecision decision = MahjongBot.decideTurn(state, seat);
                switch (decision.action()) {
                    case "ZIMO" -> state.zimo(seat, t);
                    case "KONG" -> state.turnKong(seat, decision.tile(), t);
                    default -> state.discard(seat, decision.tile(), t);
                }
            } else if ("CLAIMING".equals(state.phase())) {
                for (Integer seat : state.pendingSeats()) {
                    String action = MahjongBot.decideClaim(state, seat, state.pendingActionsOf(seat));
                    state.submitClaim(seat, action, t);
                    if (!"CLAIMING".equals(state.phase())) {
                        break;
                    }
                }
            }
            t += 1000L;
        }

        assertEquals("SETTLED", state.phase());
        assertNotNull(state.winType());
    }
}
