package com.wz.baccarat;

import java.util.Optional;

public enum BaccaratBetType {
    PLAYER("闲家", "1:1"),
    BANKER("庄家", "1:1（庄6点赢赔半）"),
    TIE("和局", "1:8"),
    PLAYER_PAIR("闲对", "1:11"),
    BANKER_PAIR("庄对", "1:11");

    private final String label;
    private final String oddsText;

    BaccaratBetType(String label, String oddsText) {
        this.label = label;
        this.oddsText = oddsText;
    }

    public String label() {
        return label;
    }

    public String oddsText() {
        return oddsText;
    }

    public static Optional<BaccaratBetType> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(BaccaratBetType.valueOf(raw.trim().toUpperCase()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
