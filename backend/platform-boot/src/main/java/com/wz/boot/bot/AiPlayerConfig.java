package com.wz.boot.bot;

import com.wz.score.game.GameCodes;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record AiPlayerConfig(
        boolean enabled,
        boolean disguiseTables,
        int targetOnline,
        String activityLevel,
        Set<String> enabledGames,
        String updatedBy,
        LocalDateTime updatedAt
) {

    public static final List<String> ALL_GAMES = List.of(
            GameCodes.DDZZ,
            GameCodes.MAHJONG,
            GameCodes.SLOT,
            GameCodes.ROULETTE,
            GameCodes.LOTTERY,
            GameCodes.BLACKJACK,
            GameCodes.BACCARAT,
            GameCodes.HOLDEM
    );

    public static final Set<String> ACTIVITY_LEVELS = Set.of("LOW", "NORMAL", "HIGH");

    public static AiPlayerConfig defaults() {
        return new AiPlayerConfig(
                true,
                true,
                12,
                "NORMAL",
                new LinkedHashSet<>(ALL_GAMES),
                "system",
                LocalDateTime.now());
    }

    public boolean isGameEnabled(String gameCode) {
        return enabled && gameCode != null && enabledGames.contains(gameCode);
    }

    public String enabledGamesCsv() {
        return ALL_GAMES.stream()
                .filter(enabledGames::contains)
                .collect(Collectors.joining(","));
    }

    public static Set<String> parseGames(String csv) {
        Set<String> valid = new LinkedHashSet<>(ALL_GAMES);
        if (csv == null || csv.isBlank()) {
            return new LinkedHashSet<>();
        }
        Set<String> parsed = new LinkedHashSet<>();
        Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(valid::contains)
                .forEach(parsed::add);
        return parsed;
    }

    public static String normalizeActivity(String level) {
        if (level == null) {
            return "NORMAL";
        }
        String upper = level.trim().toUpperCase();
        return ACTIVITY_LEVELS.contains(upper) ? upper : "NORMAL";
    }
}
