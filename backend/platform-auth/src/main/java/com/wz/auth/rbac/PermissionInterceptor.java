package com.wz.auth.rbac;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.rbac.RequirePermission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Set;

/**
 * 后台接口权限拦截器。未标注 @RequirePermission 的 /api/admin、/api/sys 接口默认拒绝，
 * 防止新增接口忘记声明权限。
 */
@Component
public class PermissionInterceptor implements HandlerInterceptor {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequirePermission permission = method.getMethodAnnotation(RequirePermission.class);
        if (permission == null) {
            permission = method.getBeanType().getAnnotation(RequirePermission.class);
        }
        if (permission == null) {
            return deny(response, "接口未配置权限");
        }

        Set<String> granted = grantedPermissions(request);
        boolean allowed = Arrays.stream(permission.value()).anyMatch(granted::contains);
        return allowed || deny(response, "没有该操作权限");
    }

    private Set<String> grantedPermissions(HttpServletRequest request) {
        Object value = request.getAttribute("permissions");
        if (value instanceof Collection<?> collection) {
            return collection.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .collect(java.util.stream.Collectors.toSet());
        }
        return Set.of();
    }

    private boolean deny(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(
                ApiResult.fail(ErrorCode.FORBIDDEN, message)));
        return false;
    }
}
