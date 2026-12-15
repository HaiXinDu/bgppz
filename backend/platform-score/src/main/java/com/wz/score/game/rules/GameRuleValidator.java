package com.wz.score.game.rules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class GameRuleValidator {
    private static final Set<String> GAMES = Set.of("slot", "roulette", "lottery", "baccarat", "blackjack", "holdem", "ddzz", "mahjong");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_WEIGHT = 1_000_000;
    private static final int MAX_PAYOUT = 100_000;
    private static final String[] SYMBOLS = {"CHERRY", "LEMON", "BELL", "CLOVER", "DIAMOND", "SEVEN", "WILD"};

    private GameRuleValidator() {
    }

    public static boolean supported(String gameCode) {
        return gameCode != null && GAMES.contains(gameCode);
    }

    public static Set<String> supportedGames() {
        return GAMES;
    }

    public static JsonNode validate(String gameCode, Map<String, Object> input) {
        if (!supported(gameCode) || input == null) {
            throw bad("规则不能为空或游戏不支持");
        }
        JsonNode node = MAPPER.valueToTree(input);
        if (!node.isObject()) {
            throw bad("规则必须是对象");
        }
        ObjectNode out = (ObjectNode) node;
        switch (gameCode) {
            case "slot" -> slot(out);
            case "roulette" -> roulette(out);
            case "lottery" -> lottery(out);
            case "baccarat" -> baccarat(out);
            case "blackjack" -> blackjack(out);
            case "holdem" -> holdem(out);
            case "ddzz" -> ddzz(out);
            case "mahjong" -> mahjong(out);
            default -> throw bad("不支持的游戏");
        }
        return canonical(out);
    }

    public static String hash(JsonNode node) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(MAPPER.writeValueAsBytes(canonical(node)));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException | java.io.IOException e) {
            throw new IllegalStateException("规则哈希失败", e);
        }
    }

    private static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            Map<String, JsonNode> sorted = new TreeMap<>();
            node.fields().forEachRemaining(entry -> sorted.put(entry.getKey(), canonical(entry.getValue())));
            ObjectNode result = MAPPER.createObjectNode();
            sorted.forEach(result::set);
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = MAPPER.createArrayNode();
            node.forEach(value -> result.add(canonical(value)));
            return result;
        }
        if (node.isNumber()) {
            if (!Double.isFinite(node.doubleValue())) {
                throw bad("数字必须是有限值");
            }
            BigDecimal normalized = node.decimalValue().stripTrailingZeros();
            if (normalized.scale() <= 0) {
                return MAPPER.getNodeFactory().numberNode(normalized.toBigIntegerExact());
            }
            return DecimalNode.valueOf(normalized);
        }
        return node.deepCopy();
    }

    public static JsonNode defaults(String gameCode) {
        Map<String, Object> values = new LinkedHashMap<>();
        switch (gameCode) {
            case "slot" -> {
                values.put("algorithmVersion", "slot-v1");
                values.put("weights", Map.of("CHERRY", 32, "LEMON", 26, "BELL", 18, "CLOVER", 12, "DIAMOND", 7, "SEVEN", 3, "WILD", 2));
                values.put("payout3", Map.of("CHERRY", 5, "LEMON", 10, "BELL", 20, "CLOVER", 45, "DIAMOND", 100, "SEVEN", 250, "WILD", 500));
                values.put("cherryPayout2", 2);
            }
            case "roulette" -> {
                values.put("algorithmVersion", "roulette-v1");
                values.put("returnMultipliers", Map.of("RED", 2, "BLACK", 2, "ODD", 2, "EVEN", 2, "LOW", 2, "HIGH", 2, "DOZEN_1", 3, "DOZEN_2", 3, "DOZEN_3", 3, "STRAIGHT", 36));
            }
            case "lottery" -> {
                values.put("algorithmVersion", "lottery-v1");
                values.put("prizeMultipliers", Map.of("FIRST", 10000, "SECOND", 2000, "THIRD", 300, "FOURTH", 20, "FIFTH", 5, "SIXTH", 2));
            }
            case "baccarat" -> {
                values.put("algorithmVersion", "baccarat-v1");
                values.put("playerReturn", 2);
                values.put("bankerReturn", 2);
                values.put("bankerSixReturn", 1.5);
                values.put("tieReturn", 9);
                values.put("pairReturn", 12);
                values.put("pushOnTie", true);
            }
            case "blackjack" -> {
                values.put("algorithmVersion", "blackjack-v1");
                values.put("dealerSoft17", "STAND");
                values.put("blackjackProfitNumerator", 3);
                values.put("blackjackProfitDenominator", 2);
                values.put("winReturn", 2);
            }
            case "holdem" -> {
                values.put("algorithmVersion", "holdem-v1");
                values.put("rakeBps", 500);
                values.put("dealerCallOffsetBps", 0);
            }
            case "ddzz" -> {
                values.put("algorithmVersion", "ddzz-v1");
                values.put("policyEnabled", true);
            }
            case "mahjong" -> {
                values.put("algorithmVersion", "mahjong-v1");
                values.put("botDifficulty", "CURRENT");
            }
            default -> throw bad("不支持的游戏");
        }
        return validate(gameCode, values);
    }

    private static void fields(ObjectNode node, String... keys) {
        Set<String> expected = Set.of(keys);
        node.fieldNames().forEachRemaining(key -> {
            if (!expected.contains(key)) {
                throw bad("未知规则字段: " + key);
            }
        });
        if (node.size() != expected.size()) {
            throw bad("规则字段不完整");
        }
    }

    private static void text(ObjectNode node, String key, String... allowed) {
        JsonNode value = node.get(key);
        if (value == null || !value.isTextual() || !Set.of(allowed).contains(value.textValue())) {
            throw bad(key + "取值不合法");
        }
    }

    private static int integer(ObjectNode node, String key, int min, int max) {
        JsonNode value = node.get(key);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()
                || value.intValue() < min || value.intValue() > max) {
            throw bad(key + "超出范围");
        }
        return value.intValue();
    }

    private static void decimal(ObjectNode node, String key, double min, double max) {
        JsonNode value = node.get(key);
        if (value == null || !value.isNumber() || !Double.isFinite(value.doubleValue())
                || value.doubleValue() < min || value.doubleValue() > max) {
            throw bad(key + "超出范围");
        }
    }

    private static long objectInts(ObjectNode node, String key, String[] names, int max) {
        JsonNode value = node.get(key);
        if (value == null || !value.isObject()) {
            throw bad(key + "字段不完整");
        }
        ObjectNode object = (ObjectNode) value;
        fields(object, names);
        long sum = 0;
        for (String name : names) {
            sum += integer(object, name, 0, max);
        }
        return sum;
    }

    private static void bool(ObjectNode node, String key) {
        if (node.get(key) == null || !node.get(key).isBoolean()) {
            throw bad(key + "必须为布尔值");
        }
    }

    private static void slot(ObjectNode node) {
        fields(node, "algorithmVersion", "weights", "payout3", "cherryPayout2");
        text(node, "algorithmVersion", "slot-v1");
        long totalWeight = objectInts(node, "weights", SYMBOLS, MAX_WEIGHT);
        if (totalWeight == 0) {
            throw bad("weights总和必须大于0");
        }
        long maxPayout3 = objectInts(node, "payout3", SYMBOLS, MAX_PAYOUT);
        integer(node, "cherryPayout2", 0, MAX_PAYOUT);
        // 防误配：当某个符号出现概率接近 100% 时，赔率不得让单线返奖超过本金，
        // 否则一次下注即可稳定套取 maxPayout 级别的派奖。
        for (String symbol : SYMBOLS) {
            long weight = node.get("weights").get(symbol).asLong();
            long payout = node.get("payout3").get(symbol).asLong();
            if (weight * 100 >= totalWeight * 90 && payout > 110) {
                throw bad("符号 " + symbol + " 命中概率过高，payout3 不得大于 110");
            }
        }
        if (maxPayout3 < 0) {
            throw bad("payout3 不能为负");
        }
    }

    private static void roulette(ObjectNode node) {
        fields(node, "algorithmVersion", "returnMultipliers");
        text(node, "algorithmVersion", "roulette-v1");
        objectInts(node, "returnMultipliers", new String[]{"RED", "BLACK", "ODD", "EVEN", "LOW", "HIGH", "DOZEN_1", "DOZEN_2", "DOZEN_3", "STRAIGHT"}, MAX_PAYOUT);
    }

    private static void lottery(ObjectNode node) {
        fields(node, "algorithmVersion", "prizeMultipliers");
        text(node, "algorithmVersion", "lottery-v1");
        objectInts(node, "prizeMultipliers", new String[]{"FIRST", "SECOND", "THIRD", "FOURTH", "FIFTH", "SIXTH"}, MAX_PAYOUT);
    }

    private static void baccarat(ObjectNode node) {
        fields(node, "algorithmVersion", "playerReturn", "bankerReturn", "bankerSixReturn", "tieReturn", "pairReturn", "pushOnTie");
        text(node, "algorithmVersion", "baccarat-v1");
        for (String key : new String[]{"playerReturn", "bankerReturn", "bankerSixReturn", "tieReturn", "pairReturn"}) {
            decimal(node, key, 0, MAX_PAYOUT);
        }
        bool(node, "pushOnTie");
    }

    private static void blackjack(ObjectNode node) {
        fields(node, "algorithmVersion", "dealerSoft17", "blackjackProfitNumerator", "blackjackProfitDenominator", "winReturn");
        text(node, "algorithmVersion", "blackjack-v1");
        text(node, "dealerSoft17", "STAND", "HIT");
        integer(node, "blackjackProfitNumerator", 0, MAX_PAYOUT);
        integer(node, "blackjackProfitDenominator", 1, MAX_PAYOUT);
        integer(node, "winReturn", 0, MAX_PAYOUT);
    }

    private static void holdem(ObjectNode node) {
        fields(node, "algorithmVersion", "rakeBps", "dealerCallOffsetBps");
        text(node, "algorithmVersion", "holdem-v1");
        integer(node, "rakeBps", 0, 10000);
        integer(node, "dealerCallOffsetBps", -10000, 10000);
    }

    private static void ddzz(ObjectNode node) {
        fields(node, "algorithmVersion", "policyEnabled");
        text(node, "algorithmVersion", "ddzz-v1");
        bool(node, "policyEnabled");
    }

    private static void mahjong(ObjectNode node) {
        fields(node, "algorithmVersion", "botDifficulty");
        text(node, "algorithmVersion", "mahjong-v1");
        text(node, "botDifficulty", "CURRENT", "EASY");
    }

    private static BizException bad(String message) {
        return new BizException(ErrorCode.BAD_REQUEST, message);
    }
}
