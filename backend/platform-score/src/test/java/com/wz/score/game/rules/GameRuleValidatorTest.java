package com.wz.score.game.rules;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GameRuleValidatorTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = {"slot", "roulette", "lottery", "baccarat", "blackjack", "holdem", "ddzz", "mahjong"})
    void defaultsAreValidAndRejectUnknownOrMissingFields(String game) {
        Map<String, Object> rules = defaults(game);
        assertEquals(GameRuleValidator.defaults(game), GameRuleValidator.validate(game, rules));
        rules.put("unknown", true);
        assertBad(game, rules);
        rules = defaults(game);
        rules.remove("algorithmVersion");
        assertBad(game, rules);
        rules = defaults(game);
        rules.put("algorithmVersion", "wrong-v1");
        assertBad(game, rules);
    }

    @Test
    void rejectsInvalidValuesForEveryGame() {
        assertInvalid("slot", "cherryPayout2", -1);
        assertInvalid("roulette", "returnMultipliers", Map.of("RED", 2));
        assertInvalid("lottery", "prizeMultipliers", Map.of("FIRST", -1));
        assertInvalid("baccarat", "pushOnTie", "true");
        assertInvalid("blackjack", "blackjackProfitDenominator", 0);
        assertInvalid("holdem", "rakeBps", 10001);
        assertInvalid("ddzz", "policyEnabled", 1);
        assertInvalid("mahjong", "botDifficulty", "HARD");
    }

    @Test
    void rejectsHugeIntegersAndNonFiniteNumbers() {
        BigInteger wrapsToZero = BigInteger.ONE.shiftLeft(128);
        assertInvalid("holdem", "rakeBps", wrapsToZero);
        Map<String, Object> slot = defaults("slot");
        nested(slot, "weights").put("CHERRY", wrapsToZero);
        assertBad("slot", slot);
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertInvalid("baccarat", "bankerSixReturn", value);
        }
    }

    @Test
    void slotNeedsPositiveTotalWeight() {
        Map<String, Object> rules = defaults("slot");
        nested(rules, "weights").replaceAll((key, value) -> 0);
        assertBad("slot", rules);
        nested(rules, "weights").put("WILD", 1);
        // 全押 WILD 且 payout3 默认 500 会让单次 spin 稳定大赔，必须拒绝
        assertBad("slot", rules);
        nested(rules, "payout3").put("WILD", 100);
        assertDoesNotThrow(() -> GameRuleValidator.validate("slot", rules));
    }

    @Test
    void acceptsSoft17ChoicesAndHoldemOffsetBoundaries() {
        for (String choice : new String[]{"STAND", "HIT"}) {
            Map<String, Object> rules = defaults("blackjack");
            rules.put("dealerSoft17", choice);
            assertDoesNotThrow(() -> GameRuleValidator.validate("blackjack", rules));
        }
        assertInvalid("blackjack", "dealerSoft17", "OTHER");
        for (int offset : new int[]{-10000, 0, 10000}) {
            Map<String, Object> rules = defaults("holdem");
            rules.put("dealerCallOffsetBps", offset);
            assertDoesNotThrow(() -> GameRuleValidator.validate("holdem", rules));
        }
        assertInvalid("holdem", "dealerCallOffsetBps", -10001);
        assertInvalid("holdem", "dealerCallOffsetBps", 10001);
    }

    @ParameterizedTest
    @ValueSource(strings = {"slot", "roulette", "lottery", "baccarat", "blackjack", "holdem", "ddzz", "mahjong"})
    void hashIgnoresObjectFieldOrderAtEveryLevel(String game) {
        JsonNode original = GameRuleValidator.defaults(game);
        Map<String, Object> reversed = reverse(defaults(game));
        assertEquals(GameRuleValidator.hash(original), GameRuleValidator.hash(mapper.valueToTree(reversed)));
        assertEquals(original, GameRuleValidator.validate(game, reversed));
    }

    @Test
    void hashNormalizesNumbersAndPreservesArrayOrder() throws Exception {
        JsonNode first = mapper.readTree("{\"b\":{\"y\":1.5000,\"x\":2.0},\"a\":[1,2.00]}");
        JsonNode same = mapper.readTree("{\"a\":[1.0,2],\"b\":{\"x\":2,\"y\":1.5}}");
        assertEquals(GameRuleValidator.hash(first), GameRuleValidator.hash(same));
        assertNotEquals(GameRuleValidator.hash(first), GameRuleValidator.hash(mapper.readTree("{\"a\":[2,1],\"b\":{\"x\":2,\"y\":1.5}}")));
        Map<String, Object> rules = defaults("baccarat");
        rules.put("playerReturn", new BigDecimal("2.000"));
        assertEquals(GameRuleValidator.hash(GameRuleValidator.defaults("baccarat")),
                GameRuleValidator.hash(GameRuleValidator.validate("baccarat", rules)));
    }

    private Map<String, Object> defaults(String game) {
        return mapper.convertValue(GameRuleValidator.defaults(game), new TypeReference<>() { });
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nested(Map<String, Object> rules, String key) {
        return (Map<String, Object>) rules.get(key);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> reverse(Map<String, Object> input) {
        Map<String, Object> result = new LinkedHashMap<>();
        input.keySet().stream().sorted(java.util.Comparator.reverseOrder()).forEach(key -> {
            Object value = input.get(key);
            result.put(key, value instanceof Map<?, ?> ? reverse((Map<String, Object>) value) : value);
        });
        return result;
    }

    private void assertInvalid(String game, String key, Object value) {
        Map<String, Object> rules = defaults(game);
        rules.put(key, value);
        assertBad(game, rules);
    }

    private void assertBad(String game, Map<String, Object> rules) {
        BizException error = assertThrows(BizException.class, () -> GameRuleValidator.validate(game, rules));
        assertEquals(ErrorCode.BAD_REQUEST, error.getErrorCode());
    }
}
