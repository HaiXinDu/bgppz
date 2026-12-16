package com.wz.auth.api;

import com.wz.auth.captcha.CaptchaService;
import com.wz.auth.crypto.PasswordHasher;
import com.wz.auth.handoff.AuthHandoffService;
import com.wz.auth.jwt.JwtService;
import com.wz.auth.rbac.RbacService;
import com.wz.auth.repo.UserRepository;
import com.wz.auth.reset.PasswordResetService;
import com.wz.auth.web.LoginThrottle;
import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.score.CoinLedger;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,32}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern HAS_LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern HAS_DIGIT = Pattern.compile("\\d");
    private static final String DUMMY_HASH = PasswordHasher.hash("dummy-timing-guard");

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final CaptchaService captchaService;
    private final LoginThrottle loginThrottle;
    private final PasswordResetService passwordResetService;
    private final RbacService rbacService;
    private final AuthHandoffService authHandoffService;
    private final CoinLedger coinLedger;

    public AuthController(UserRepository userRepository, JwtService jwtService,
                          CaptchaService captchaService, LoginThrottle loginThrottle,
                          PasswordResetService passwordResetService, RbacService rbacService,
                          AuthHandoffService authHandoffService, CoinLedger coinLedger) {
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.captchaService = captchaService;
        this.loginThrottle = loginThrottle;
        this.passwordResetService = passwordResetService;
        this.rbacService = rbacService;
        this.authHandoffService = authHandoffService;
        this.coinLedger = coinLedger;
    }

    @GetMapping("/captcha")
    public ApiResult<CaptchaService.Challenge> captcha() {
        return ApiResult.ok(captchaService.create());
    }

    @PostMapping("/register")
    @Transactional
    public ApiResult<Map<String, Object>> register(@RequestBody RegisterRequest request) {
        captchaService.verify(request.captchaId(), request.captchaAnswer());
        validateUsername(request.username());
        validateEmail(request.email());
        validatePassword(request.password());

        if (userRepository.findByUsername(request.username()).isPresent()) {
            throw new BizException(ErrorCode.CONFLICT, "用户名已被占用");
        }
        String email = request.email().trim().toLowerCase();
        if (userRepository.findByEmail(email).isPresent()) {
            throw new BizException(ErrorCode.CONFLICT, "邮箱已被注册");
        }

        String nickname = request.nickname() == null || request.nickname().isBlank()
                ? request.username()
                : request.nickname().trim();
        long userId = userRepository.create(request.username(), email, nickname,
                PasswordHasher.hash(request.password()), "PLAYER");
        int coin = coinLedger.grantInitial(userId);
        return ApiResult.ok(tokenBody(userId, nickname, "PLAYER", email, coin));
    }

    @PostMapping("/login")
    public ApiResult<Map<String, Object>> login(@RequestBody LoginRequest request) {
        captchaService.verify(request.captchaId(), request.captchaAnswer());
        if (request.account() == null || request.password() == null || request.password().length() > 128) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请输入账号和密码");
        }
        UserRepository.UserRow row = userRepository.findByAccount(request.account()).orElse(null);
        String throttleKey = row != null ? row.username() : request.account();
        loginThrottle.check(throttleKey);

        boolean verified = row != null && !row.bot() && row.passwordHash() != null
                ? PasswordHasher.verify(request.password(), row.passwordHash())
                : PasswordHasher.verify(request.password(), DUMMY_HASH) && false;
        if (!verified) {
            loginThrottle.recordFailure(throttleKey);
            throw new BizException(ErrorCode.UNAUTHORIZED, "账号或密码错误");
        }
        if ("BANNED".equals(row.status())) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已被封禁，请联系管理员");
        }
        loginThrottle.clear(request.account());
        loginThrottle.clear(row.username());
        if (row.email() != null && !row.email().isBlank()) {
            loginThrottle.clear(row.email());
        }
        userRepository.markLogin(row.id());
        return ApiResult.ok(tokenBody(row.id(), row.nickname(), row.role(), row.email(), row.coin()));
    }

    /**
     * 找回密码第一步：校验验证码后向绑定邮箱发送验证码。
     * 无论账号是否存在、是否绑定邮箱，都返回相同结果，避免账号枚举。
     */
    @PostMapping("/reset-code")
    public ApiResult<Void> sendResetCode(@RequestBody ResetCodeRequest request,
                                         HttpServletRequest http) {
        captchaService.verify(request.captchaId(), request.captchaAnswer());
        passwordResetService.checkRequestAllowed(clientIp(http));
        if (request.account() == null || request.account().isBlank()) {
            return ApiResult.ok();
        }
        userRepository.findByAccount(request.account()).ifPresent(row -> {
            if (!row.bot() && row.email() != null && !row.email().isBlank()) {
                try {
                    passwordResetService.issue(row.username(), row.email());
                } catch (RuntimeException e) {
                    log.warn("重置验证码发送失败: {}", e.getMessage());
                }
            }
        });
        return ApiResult.ok();
    }

    /**
     * 找回密码第二步：校验邮箱验证码后重置密码。
     */
    @PostMapping("/reset-password")
    public ApiResult<Void> resetPassword(@RequestBody ResetRequest request) {
        validatePassword(request.newPassword());
        UserRepository.UserRow row = userRepository.findByAccount(request.account()).orElse(null);
        if (row == null || row.bot()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "验证码已过期，请重新获取");
        }
        passwordResetService.verify(row.username(), request.code());
        userRepository.updatePassword(row.id(), PasswordHasher.hash(request.newPassword()));
        loginThrottle.clear(row.username());
        if (row.email() != null && !row.email().isBlank()) {
            loginThrottle.clear(row.email());
        }
        passwordResetService.clearCooldown(row.username());
        return ApiResult.ok();
    }

    /**
     * 为门户跳转牌桌签发一次性交接码，避免把 JWT 放进 URL。
     */
    @PostMapping("/handoff")
    public ApiResult<Map<String, Object>> handoff(HttpServletRequest request) {
        Object userId = request.getAttribute("userId");
        if (!(userId instanceof Long id)) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        String code = authHandoffService.issue(id);
        return ApiResult.ok(Map.of("code", code, "expiresIn", authHandoffService.ttlSeconds()));
    }

    /**
     * 牌桌启动时用一次性交接码换取正常 JWT。
     */
    @PostMapping("/handoff/exchange")
    public ApiResult<Map<String, Object>> exchangeHandoff(@RequestBody HandoffRequest request) {
        long userId = authHandoffService.consume(request.code())
                .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED, "交接码已失效，请重新进入"));
        UserRepository.UserRow row = userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED, "账号不存在"));
        if ("BANNED".equals(row.status())) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已被封禁");
        }
        return ApiResult.ok(tokenBody(row.id(), row.nickname(), row.role(), row.email(), row.coin()));
    }

    @GetMapping("/me")
    public ApiResult<Map<String, Object>> me(HttpServletRequest request) {
        Object userId = request.getAttribute("userId");
        if (!(userId instanceof Long id)) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        UserRepository.UserRow row = userRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED, "账号不存在"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", row.id());
        body.put("username", row.username());
        body.put("nickname", row.nickname());
        body.put("email", row.email());
        body.put("coin", row.coin());
        body.put("role", row.role());
        putRbac(body, id);
        return ApiResult.ok(body);
    }

    @Value("${platform.auth.trust-proxy:false}")
    private boolean trustProxy;

    private String clientIp(HttpServletRequest request) {
        if (trustProxy) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }

    private Map<String, Object> tokenBody(long userId, String nickname, String role, String email, int coin) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", jwtService.issue(userId, nickname, role));
        body.put("userId", userId);
        body.put("nickname", nickname);
        body.put("role", role);
        body.put("email", email);
        body.put("coin", coin);
        putRbac(body, userId);
        return body;
    }

    private void putRbac(Map<String, Object> body, long userId) {
        RbacService.UserAccess access = rbacService.accessOf(userId);
        body.put("roles", access.roles());
        body.put("permissions", access.permissions());
        body.put("admin", access.admin());
    }

    private void validateUsername(String username) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "用户名需为 3~32 位字母、数字或下划线");
        }
    }

    private void validateEmail(String email) {
        if (email == null || !EMAIL.matcher(email.trim()).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请输入有效的邮箱地址");
        }
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 8 || password.length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "密码长度需为 8~64 位");
        }
        if (!HAS_LETTER.matcher(password).find() || !HAS_DIGIT.matcher(password).find()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "密码需同时包含字母和数字");
        }
    }

    public record RegisterRequest(String username, String email, String nickname, String password,
                                  String captchaId, Integer captchaAnswer) {
    }

    public record LoginRequest(String account, String password, String captchaId, Integer captchaAnswer) {
    }

    public record ResetCodeRequest(String account, String captchaId, Integer captchaAnswer) {
    }

    public record ResetRequest(String account, String code, String newPassword) {
    }

    public record HandoffRequest(String code) {
    }
}
