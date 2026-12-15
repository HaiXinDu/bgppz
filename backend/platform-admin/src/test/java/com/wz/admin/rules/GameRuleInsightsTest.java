package com.wz.admin.rules;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wz.admin.rules.GameRuleInsights.Command;
import com.wz.common.exception.BizException;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import com.wz.score.game.rules.GameRuleModels;
import com.wz.score.game.rules.GameRuleRepository;
import com.wz.score.game.rules.GameRuleService;
import com.wz.score.game.rules.GameRuleStatsRepository;
import com.wz.score.game.rules.GameRuleValidator;
import com.wz.score.game.rules.RoundRules;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GameRuleInsightsTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final GameRuleRepository repo = mock(GameRuleRepository.class);
    private final GameRuleStatsRepository stats = mock(GameRuleStatsRepository.class);
    private final GameCatalogRepository catalog = mock(GameCatalogRepository.class);
    private final GameRuleInsights service = new GameRuleInsights(new GameRuleService(repo, mapper, 5), catalog, stats);

    private void game(String code) {
        when(repo.gameExists(code)).thenReturn(true);
        when(catalog.findByCode(code)).thenReturn(Optional.of(
                new GameConfig(code, "", "", "", "", true, false, 10, 100, 100, 0, null)));
    }

    @Test
    void seededPreviewsCoverAllEnginesAndCompetitiveBoundaries() {
        for (var code : GameRuleValidator.supportedGames()) {
            game(code);
            var command = new Command(null, BigDecimal.valueOf(300), "fixed", 10);
            var result = service.simulate(code, command);
            assertFalse(result.strategy().isBlank());
            assertEquals(code + "-v1", result.rules().get("algorithmVersion").asText());
            if (List.of("ddzz", "mahjong", "holdem").contains(code)) {
                assertEquals(0, result.rounds());
                assertNull(result.rtp());
                assertNull(result.winRate());
                continue;
            }
            var again = service.simulate(code, command);
            assertEquals(300, result.rounds());
            assertEquals(result.totalPayout(), again.totalPayout());
            assertEquals(result.totalBet(), again.totalBet());
            assertEquals(result.winRate(), again.winRate());
            assertTrue(result.maxPayout() <= 100);
            assertTrue(result.winRate() > 0 && result.winRate() < 100);
            assertEquals(100.0 * result.totalPayout() / result.totalBet(), result.rtp());
            if (code.equals("blackjack")) assertTrue(result.totalBet() > 3000);
            else assertEquals(3000, result.totalBet());
        }
        verifyNoInteractions(stats);
    }

    @Test
    void candidateOverridesSavedDraftAndUsesRealSlotCap() {
        game("slot");
        ObjectNode draft = (ObjectNode) GameRuleValidator.defaults("slot");
        var weights = (ObjectNode) draft.get("weights");
        weights.fieldNames().forEachRemaining(key -> weights.put(key, key.equals("CHERRY") ? 1 : 0));
        when(repo.draft("slot")).thenReturn(Optional.of(new GameRuleModels.Draft(1, draft)));
        var saved = service.simulate("slot", new Command(null, BigDecimal.ONE, "s", null));
        assertEquals(50, saved.maxPayout());
        assertFalse(saved.capReached());
        ObjectNode candidate = draft.deepCopy();
        ((ObjectNode) candidate.get("payout3")).put("CHERRY", 100);
        var result = service.simulate("slot", new Command(mapper.convertValue(candidate, new TypeReference<>() {}),
                null, "s", null));
        assertEquals(10_000, result.rounds());
        assertEquals(100_000, result.totalBet());
        assertEquals(1_000_000, result.totalPayout());
        assertTrue(result.capReached());
        assertEquals(100.0, result.winRate());
        assertNotEquals(saved.rulesHash(), result.rulesHash());
        verify(repo, never()).lockGame(any());
    }

    @Test
    void boundsAndValidationApplyBeforeSampling() {
        game("slot");
        for (String invalid : List.of("-1", "0", "0.5", "1.2", "100001")) {
            assertThrows(BizException.class, () -> service.simulate("slot", new Command(null, new BigDecimal(invalid), null, null)));
        }
        assertThrows(BizException.class, () -> service.simulate("slot", new Command(null, null, null, 11)));
        assertThrows(BizException.class, () -> service.simulate("slot", new Command(java.util.Map.of(), null, null, null)));
        assertThrows(BizException.class, () -> service.simulate("slot", new Command(null, null, "x".repeat(129), null)));
    }

    @Test
    void fixedCardBaselineMatchesSeededSimulationAndRepricesTheSameDeals() {
        game("baccarat");
        var defaults = (ObjectNode) GameRuleValidator.defaults("baccarat");
        var modified = defaults.deepCopy();
        modified.put("bankerSixReturn", 3);
        modified.put("pushOnTie", false);
        when(stats.totals("baccarat")).thenReturn(List.of(
                new GameRuleStatsRepository.Totals(2, modified, 1, 10, 0),
                new GameRuleStatsRepository.Totals(1, defaults, 1, 10, 20)));
        var rows = service.versionStats("baccarat").versions();
        var simulated = service.simulate("baccarat", new Command(mapper.convertValue(modified, new TypeReference<>() {}),
                null, "rules-baseline-v1", null));
        assertEquals(simulated.rtp(), rows.getFirst().expectedRtp());
        assertNotEquals(rows.getFirst().expectedRtp(), rows.getLast().expectedRtp());
    }

    @Test
    void referenceUsesEachVersionsOwnRulesAndDoesNotInventZeroSampleRates() {
        game("roulette");
        ObjectNode defaults = (ObjectNode) GameRuleValidator.defaults("roulette");
        ObjectNode modified = defaults.deepCopy();
        ((ObjectNode) modified.get("returnMultipliers")).put("RED", 0);
        when(stats.totals("roulette")).thenReturn(List.of(
                new GameRuleStatsRepository.Totals(2, modified, 0, 0, 0),
                new GameRuleStatsRepository.Totals(1, defaults, 2, 100, 90)));
        var versions = service.versionStats("roulette").versions();
        assertNull(versions.getFirst().actualRtp());
        assertEquals(90.0, versions.getLast().actualRtp());
        assertTrue(versions.getLast().expectedRtp() > versions.getFirst().expectedRtp());
        // A straight bet of 10 returns at most 100 in this catalog.
        assertEquals(100.0 * (9 * 360 + 100) / 3700, versions.getLast().expectedRtp(), 1e-8);
        var lotto = new RuleSampler("lottery", RoundRules.builtIn(5).current("lottery", 100), 10);
        assertTrue(lotto.reference() > 0 && lotto.reference() < 100);
    }
}
