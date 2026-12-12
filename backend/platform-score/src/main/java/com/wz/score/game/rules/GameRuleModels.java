package com.wz.score.game.rules;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.Map;

public final class GameRuleModels {
    private GameRuleModels() {
    }

    public record Draft(long revision, JsonNode rules) {
    }

    public record Active(String id, int version, JsonNode rules, String rulesHash,
                         String createdBy, LocalDateTime createdAt, String reason) {
    }

    public record RulesState(String gameCode, boolean runtimeIntegrated, Draft draft,
                             long activeRevision, Active active, JsonNode defaults) {
    }

    public record Version(String id, String gameCode, int version, JsonNode rules,
                          String rulesHash, String createdBy, LocalDateTime createdAt, String reason) {
    }

    public record Validated(String rulesHash, JsonNode rules) {
    }

    public record DraftCommand(long expectedRevision, Map<String, Object> rules) {
    }

    public record ValidateCommand(Map<String, Object> rules) {
    }

    public record PublishCommand(long expectedDraftRevision, long expectedActiveRevision, String reason) {
    }

    public record RollbackCommand(String versionId, long expectedActiveRevision, String reason) {
    }
}
