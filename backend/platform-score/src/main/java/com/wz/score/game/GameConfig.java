package com.wz.score.game;

import java.time.LocalDateTime;

public record GameConfig(
        String gameCode,
        String name,
        String category,
        String routePath,
        String description,
        boolean enabled,
        boolean comingSoon,
        int minBet,
        int maxBet,
        int maxPayout,
        int sortNo,
        LocalDateTime updatedAt
) {
}
