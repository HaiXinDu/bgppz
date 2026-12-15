package com.wz.admin.api;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.score.game.rules.GameRuleModels;
import com.wz.score.game.rules.GameRuleService;
import com.wz.admin.rules.GameRuleInsights;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/games/{gameCode}/rules")
public class GameRuleAdminController {
    private final GameRuleService service;
    private final GameRuleInsights insights;

    public GameRuleAdminController(GameRuleService service, GameRuleInsights insights) {
        this.service = service;
        this.insights = insights;
    }

    @PostMapping("/simulate")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<GameRuleInsights.Preview> simulate(@PathVariable("gameCode") String gameCode,
                                                       @RequestBody GameRuleInsights.Command command) {
        requireCommand(command);
        return ApiResult.ok(insights.simulate(gameCode, command));
    }

    @GetMapping("/version-stats")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<GameRuleInsights.Report> versionStats(@PathVariable("gameCode") String gameCode) {
        return ApiResult.ok(insights.versionStats(gameCode));
    }

    @GetMapping
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<GameRuleModels.RulesState> get(@PathVariable("gameCode") String gameCode) {
        return ApiResult.ok(service.get(gameCode));
    }

    @PutMapping("/draft")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<GameRuleModels.RulesState> saveDraft(@PathVariable("gameCode") String gameCode,
                                                        @RequestBody GameRuleModels.DraftCommand command,
                                                        HttpServletRequest request) {
        requireCommand(command);
        return ApiResult.ok(service.saveDraft(gameCode, command.expectedRevision(), command.rules(), actorName(request)));
    }

    @PostMapping("/validate")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<GameRuleModels.Validated> validate(@PathVariable("gameCode") String gameCode,
                                                      @RequestBody GameRuleModels.ValidateCommand command) {
        requireCommand(command);
        return ApiResult.ok(service.validate(gameCode, command.rules()));
    }

    @PostMapping("/publish")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<GameRuleModels.RulesState> publish(@PathVariable("gameCode") String gameCode,
                                                      @RequestBody GameRuleModels.PublishCommand command,
                                                      HttpServletRequest request) {
        requireCommand(command);
        return ApiResult.ok(service.publish(gameCode, command.expectedDraftRevision(), command.expectedActiveRevision(),
                command.reason(), actorName(request)));
    }

    @GetMapping("/versions")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<List<GameRuleModels.Version>> versions(@PathVariable("gameCode") String gameCode,
                                                          @RequestParam(defaultValue = "50") int limit,
                                                          @RequestParam(defaultValue = "0") int offset) {
        return ApiResult.ok(service.versions(gameCode, limit, offset));
    }

    @PostMapping("/rollback")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<GameRuleModels.RulesState> rollback(@PathVariable("gameCode") String gameCode,
                                                       @RequestBody GameRuleModels.RollbackCommand command,
                                                       HttpServletRequest request) {
        requireCommand(command);
        return ApiResult.ok(service.rollback(gameCode, command.versionId(), command.expectedActiveRevision(),
                command.reason(), actorName(request)));
    }

    private void requireCommand(Object command) {
        if (command == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
    }

    private String actorName(HttpServletRequest request) {
        Object nickname = request.getAttribute("nickname");
        Object userId = request.getAttribute("userId");
        String name = nickname == null ? "unknown" : String.valueOf(nickname);
        String actor = userId instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }
}
