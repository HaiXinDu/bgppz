package com.wz.score.game.rules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Capture once when accepting a new round. Never consult the current version mid-hand. */
public interface RoundRules {
    record Snapshot(int version, JsonNode values, int maxPayout) {
        public int number(String key) {
            return values.required(key).intValue();
        }

        public int multiplier(String group, Enum<?> key) {
            return values.required(group).required(key.name()).intValue();
        }
    }

    Snapshot current(String code, int maxPayout);
    void bind(String code, long id, Snapshot rules);
    Snapshot forRound(String code, long id, int legacyMaxPayout);

    default Snapshot start(String code, long id, int maxPayout) {
        Snapshot rules = current(code, maxPayout);
        bind(code, id, rules);
        return rules;
    }

    static JsonNode defaults(String code, int rakePercent) {
        ObjectNode rules = (ObjectNode) GameRuleValidator.defaults(code);
        if ("holdem".equals(code)) {
            rules.put("rakeBps", rakePercent * 100);
        }
        return rules;
    }

    /** Standalone engines without a database use only the built-in rules. */
    static RoundRules builtIn(int rakePercent) {
        return new RoundRules() {
            public Snapshot current(String code, int cap) {
                return new Snapshot(0, defaults(code, rakePercent), cap);
            }
            public void bind(String code, long id, Snapshot rules) { }
            public Snapshot forRound(String code, long id, int cap) { return current(code, cap); }
        };
    }
}
