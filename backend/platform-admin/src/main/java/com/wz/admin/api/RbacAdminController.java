package com.wz.admin.api;

import com.wz.auth.rbac.RbacService;
import com.wz.common.api.ApiResult;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 角色权限管理。默认只有 SUPER_ADMIN 持有 role:manage 权限。
 */
@RestController
@RequestMapping("/api/sys/rbac")
@RequirePermission(RbacPermissions.ROLE_MANAGE)
public class RbacAdminController {

    private final RbacService rbacService;

    public RbacAdminController(RbacService rbacService) {
        this.rbacService = rbacService;
    }

    @GetMapping("/roles")
    public ApiResult<List<RbacService.RoleView>> roles() {
        return ApiResult.ok(rbacService.listRoles());
    }

    @GetMapping("/permissions")
    public ApiResult<List<RbacService.PermissionView>> permissions() {
        return ApiResult.ok(rbacService.listPermissions());
    }

    @PostMapping("/roles")
    public ApiResult<RbacService.RoleView> createRole(@RequestBody RoleCommand command,
                                                      HttpServletRequest request) {
        return ApiResult.ok(rbacService.createRole(command.code(), command.name(),
                command.description(), command.permissions(), actor(request)));
    }

    @PutMapping("/roles/{code}")
    public ApiResult<RbacService.RoleView> updateRole(@PathVariable("code") String code,
                                                      @RequestBody RoleCommand command,
                                                      HttpServletRequest request) {
        return ApiResult.ok(rbacService.updateRole(code, command.name(),
                command.description(), command.permissions(), actor(request)));
    }

    @DeleteMapping("/roles/{code}")
    public ApiResult<Void> deleteRole(@PathVariable("code") String code, HttpServletRequest request) {
        rbacService.deleteRole(code, actor(request));
        return ApiResult.ok();
    }

    private String actor(HttpServletRequest request) {
        Object nickname = request.getAttribute("nickname");
        Object userId = request.getAttribute("userId");
        String name = nickname == null ? "admin" : String.valueOf(nickname);
        String actor = userId instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }

    public record RoleCommand(String code, String name, String description, List<String> permissions) {
    }
}
