package com.wz.admin.api;

import com.wz.admin.repo.PolicyRepository;
import com.wz.common.api.ApiResult;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.mahjong.MahjongRepository;
import com.wz.mahjong.MahjongService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 运营后台欢乐麻将牌桌监控与对局查询接口。
 */
@RestController
@RequestMapping("/api/admin/mahjong")
public class MahjongAdminController {

    private final MahjongService mahjongService;
    private final PolicyRepository policyRepository;

    public MahjongAdminController(MahjongService mahjongService, PolicyRepository policyRepository) {
        this.mahjongService = mahjongService;
        this.policyRepository = policyRepository;
    }

    @GetMapping("/tables")
    @RequirePermission(RbacPermissions.TABLE_READ)
    public ApiResult<List<Map<String, Object>>> tables() {
        return ApiResult.ok(mahjongService.onlineTablesForAdmin());
    }

    @PostMapping("/tables/{tableId}/dissolve")
    @RequirePermission(RbacPermissions.TABLE_DISSOLVE)
    public ApiResult<Void> dissolve(@PathVariable("tableId") long tableId, HttpServletRequest request) {
        mahjongService.dissolveTable(tableId);
        policyRepository.auditUser(0L, actorName(request), "MAHJONG_DISSOLVE", String.valueOf(tableId));
        return ApiResult.ok();
    }

    @GetMapping("/matches")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<List<MahjongRepository.MahjongMatchRecord>> matches(
            @RequestParam(defaultValue = "15") int limit) {
        return ApiResult.ok(mahjongService.recentMatchesForAdmin(limit));
    }

    private String actorName(HttpServletRequest request) {
        Object value = request.getAttribute("nickname");
        Object idValue = request.getAttribute("userId");
        String name = value == null ? "unknown" : String.valueOf(value);
        String actor = idValue instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }
}
