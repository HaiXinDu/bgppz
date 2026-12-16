package com.wz.score.game.rules;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class GameRuleService {
    private final GameRuleRepository repository;
    private final ObjectMapper mapper;
    private final int rakePercent;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private JdbcRoundRules jdbcRoundRules;

    public GameRuleService(GameRuleRepository repository, ObjectMapper mapper,
                           @Value("${platform.holdem.rake-percent:5}") int rakePercent) {
        this.repository = repository;
        this.mapper = mapper;
        this.rakePercent = Math.max(0, Math.min(rakePercent, 50));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GameRuleModels.RulesState get(String code) {
        ensureGame(code);
        return state(code);
    }

    @Transactional(readOnly = true)
    public GameRuleModels.Validated validate(String code, Map<String, Object> rules) {
        ensureGame(code);
        JsonNode node = GameRuleValidator.validate(code, rules);
        return new GameRuleModels.Validated(GameRuleValidator.hash(node), node);
    }

    /** Resolve a candidate without saving, publishing or holding a connection during simulation. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GameRuleModels.Validated previewRules(String code, Map<String, Object> candidate) {
        if (candidate != null) return validate(code, candidate);
        var current = get(code);
        var values = current.draft() != null ? current.draft().rules()
                : current.active() != null ? current.active().rules() : current.defaults();
        var checked = validateStored(code, values);
        return new GameRuleModels.Validated(GameRuleValidator.hash(checked), checked);
    }

    @Transactional(readOnly = true)
    public List<GameRuleModels.Version> versions(String code, int limit, int offset) {
        ensureGame(code);
        if (limit < 1 || limit > 50 || offset < 0) {
            throw bad("分页参数范围不合法");
        }
        return repository.versions(code, limit, offset);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GameRuleModels.RulesState saveDraft(String code, long expected, Map<String, Object> rules, String actor) {
        ensureGame(code);
        JsonNode checked = GameRuleValidator.validate(code, rules);
        repository.lockGame(code);
        GameRuleModels.Draft before = repository.draft(code).orElse(null);
        long revision = before == null ? 0 : before.revision();
        if (expected != revision) {
            throw conflict("草稿版本冲突");
        }
        repository.upsertDraft(code, revision + 1, checked, actor);
        GameRuleModels.Draft after = repository.draft(code).orElseThrow();
        audit(actor, code, "SAVE_DRAFT", draftSnapshot(before), draftSnapshot(after), "");
        return state(code);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GameRuleModels.RulesState publish(String code, long expectedDraft, long expectedActive, String reason, String actor) {
        ensureGame(code);
        validateReason(reason);
        repository.lockGame(code);
        GameRuleModels.Draft draft = repository.draft(code).orElseThrow(() -> conflict("没有可发布草稿"));
        if (draft.revision() != expectedDraft) {
            throw conflict("草稿版本冲突");
        }
        long activeRevision = repository.activeRevision(code);
        if (activeRevision != expectedActive) {
            throw conflict("生效版本冲突");
        }
        GameRuleModels.Active before = repository.active(code).orElse(null);
        JsonNode checked = validateStored(code, draft.rules());
        long id = repository.insertVersion(code, checked, GameRuleValidator.hash(checked), actor, reason.trim());
        repository.setActive(code, id, activeRevision + 1);
        if (jdbcRoundRules != null) {
            jdbcRoundRules.evict(code);
        }
        GameRuleModels.Active after = repository.active(code).orElseThrow();
        audit(actor, code, "PUBLISH", activeSnapshot(before, activeRevision),
                activeSnapshot(after, activeRevision + 1), reason.trim());
        return state(code);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GameRuleModels.RulesState rollback(String code, String versionId, long expectedActive, String reason, String actor) {
        ensureGame(code);
        validateReason(reason);
        repository.lockGame(code);
        long activeRevision = repository.activeRevision(code);
        if (activeRevision != expectedActive) {
            throw conflict("生效版本冲突");
        }
        long id;
        try {
            id = Long.parseLong(versionId);
        } catch (NumberFormatException e) {
            throw bad("versionId不合法");
        }
        GameRuleModels.Version version = repository.version(code, id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "规则版本不存在"));
        GameRuleModels.Active before = repository.active(code).orElse(null);
        JsonNode checked = validateStored(code, version.rules());
        long newId = repository.insertVersion(code, checked, GameRuleValidator.hash(checked), actor, reason.trim());
        repository.setActive(code, newId, activeRevision + 1);
        if (jdbcRoundRules != null) {
            jdbcRoundRules.evict(code);
        }
        GameRuleModels.Active after = repository.active(code).orElseThrow();
        Map<String, Object> afterSnapshot = activeSnapshot(after, activeRevision + 1);
        afterSnapshot.put("sourceVersionId", version.id());
        audit(actor, code, "ROLLBACK", activeSnapshot(before, activeRevision), afterSnapshot, reason.trim());
        return state(code);
    }

    private JsonNode validateStored(String code, JsonNode rules) {
        Map<String, Object> values = mapper.convertValue(rules, new TypeReference<>() { });
        return GameRuleValidator.validate(code, values);
    }

    private Map<String, Object> draftSnapshot(GameRuleModels.Draft draft) {
        if (draft == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("revision", draft.revision());
        result.put("rules", draft.rules());
        result.put("rulesHash", GameRuleValidator.hash(draft.rules()));
        return result;
    }

    private Map<String, Object> activeSnapshot(GameRuleModels.Active active, long revision) {
        if (active == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", active.id());
        result.put("version", active.version());
        result.put("revision", revision);
        result.put("rules", active.rules());
        result.put("rulesHash", active.rulesHash());
        return result;
    }

    private void audit(String actor, String code, String operation, Map<String, Object> before,
                       Map<String, Object> after, String reason) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("gameCode", code);
        detail.put("operation", operation);
        detail.put("before", before);
        detail.put("after", after);
        detail.put("beforeVersion", before == null ? null : before.get("version"));
        detail.put("afterVersion", after.get("version"));
        detail.put("beforeRulesHash", before == null ? null : before.get("rulesHash"));
        detail.put("afterRulesHash", after.get("rulesHash"));
        detail.put("reason", reason);
        try {
            repository.audit(actor, mapper.writeValueAsString(detail));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化规则审计失败", e);
        }
    }

    private GameRuleModels.RulesState state(String code) {
        return new GameRuleModels.RulesState(code, true, repository.draft(code).orElse(null),
                repository.activeRevision(code), repository.active(code).orElse(null), defaults(code));
    }

    private JsonNode defaults(String code) {
        return RoundRules.defaults(code, rakePercent);
    }

    private void ensureGame(String code) {
        if (!GameRuleValidator.supported(code)) {
            throw bad("不支持规则配置的游戏");
        }
        if (!repository.gameExists(code)) {
            throw new BizException(ErrorCode.NOT_FOUND, "游戏不存在");
        }
    }

    private void validateReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 255) {
            throw bad("reason不能为空且最多255字");
        }
    }

    private BizException bad(String message) {
        return new BizException(ErrorCode.BAD_REQUEST, message);
    }

    private BizException conflict(String message) {
        return new BizException(ErrorCode.CONFLICT, message);
    }
}
