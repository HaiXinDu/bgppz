package com.wz.auth.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.auth.rbac.RbacService;
import com.wz.auth.repo.UserRepository;
import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.auth.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.ZoneId;
import java.util.Optional;

/**
 * 鉴权过滤器：
 *   /api/admin/**、/api/sys/** 需要至少一个后台角色，具体操作由 @RequirePermission 校验。
 *   玩家接口需要登录且账号未被封禁。
 *
 * 每次请求回查数据库，角色、权限、封禁状态变更立即生效，不必等令牌过期。
 */
@Component
public class AuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final TokenService tokenService;
    private final UserRepository userRepository;
    private final RbacService rbacService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AuthFilter(TokenService tokenService, UserRepository userRepository, RbacService rbacService) {
        this.tokenService = tokenService;
        this.userRepository = userRepository;
        this.rbacService = rbacService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean sysPath = under(path, "/api/sys");
        boolean adminPath = under(path, "/api/admin");
        boolean rechargeCallback = path.equals("/api/recharge/callback");
        boolean playerPath = under(path, "/api/tables")
                || under(path, "/api/hands")
                || under(path, "/api/leaderboard/me")
                || under(path, "/api/auth/me")
                || under(path, "/api/wallet")
                || path.equals("/api/lobby/presence")
                || (under(path, "/api/slot") && !path.equals("/api/slot/config"))
                || (under(path, "/api/lottery")
                        && !path.equals("/api/lottery/config")
                        && !path.equals("/api/lottery/issues"))
                || (under(path, "/api/roulette")
                        && !path.equals("/api/roulette/state")
                        && !path.equals("/api/roulette/history"))
                || (under(path, "/api/mahjong") && !path.equals("/api/mahjong/config"))
                || (under(path, "/api/blackjack") && !path.equals("/api/blackjack/config"))
                || (under(path, "/api/baccarat") && !path.equals("/api/baccarat/config"))
                || (under(path, "/api/holdem") && !path.equals("/api/holdem/config"))
                || path.equals("/api/auth/handoff")
                || (under(path, "/api/recharge") && !rechargeCallback);
        if (!sysPath && !adminPath && !playerPath) {
            chain.doFilter(request, response);
            return;
        }

        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER)) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "请先登录");
            return;
        }
        Optional<TokenService.Identity> identity = tokenService.verify(header.substring(BEARER.length()));
        if (identity.isEmpty()) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHORIZED,
                    "登录已过期，请重新登录");
            return;
        }

        long userId = identity.get().userId();
        UserRepository.AuthState row = userRepository.findAuthState(userId).orElse(null);
        if (row == null) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHORIZED,
                    "账号不存在");
            return;
        }
        if ("BANNED".equals(row.status())) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN, ErrorCode.FORBIDDEN,
                    "账号已被封禁");
            return;
        }
        if (row.passwordUpdatedAt() != null && identity.get().issuedAtMillis() > 0) {
            long updatedAtMillis = row.passwordUpdatedAt()
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (identity.get().issuedAtMillis() < updatedAtMillis) {
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHORIZED,
                        "密码已修改，请重新登录");
                return;
            }
        }

        if (sysPath || adminPath) {
            RbacService.UserAccess access = rbacService.accessOf(userId);
            if (!access.admin()) {
                writeError(response, HttpServletResponse.SC_FORBIDDEN, ErrorCode.FORBIDDEN,
                        "需要后台权限");
                return;
            }
            request.setAttribute("roles", access.roles());
            request.setAttribute("permissions", access.permissions());
        }

        request.setAttribute("role", row.role());
        request.setAttribute("userId", userId);
        request.setAttribute("nickname", identity.get().nickname());
        chain.doFilter(request, response);
    }

    private static boolean under(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    private void writeError(HttpServletResponse response, int status, ErrorCode code,
                            String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(ApiResult.fail(code, message)));
    }
}
