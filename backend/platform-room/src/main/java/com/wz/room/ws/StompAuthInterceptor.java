package com.wz.room.ws;

import com.wz.common.auth.AccountGuard;
import com.wz.common.auth.TokenService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * STOMP CONNECT 鉴权。校验通过后把 userId 写进会话属性，
 * 后续 /app/table/* 一律以会话身份为准，不再信任客户端传的 userId。
 */
public class StompAuthInterceptor implements ChannelInterceptor {

    private static final Logger log = LoggerFactory.getLogger(StompAuthInterceptor.class);
    private static final String BEARER = "Bearer ";
    private static final String AUTH_HEADER = "authorization";

    private final TokenService tokenService;
    private final AccountGuard accountGuard;

    public StompAuthInterceptor(TokenService tokenService, AccountGuard accountGuard) {
        this.tokenService = tokenService;
        this.accountGuard = accountGuard;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || !StompCommand.CONNECT.equals(accessor.getCommand())) {
            return message;
        }
        if (log.isDebugEnabled()) {
            log.debug("STOMP CONNECT session={}", accessor.getSessionId());
        }
        String header = findAuthorization(accessor);
        if (header == null || !header.startsWith(BEARER)) {
            log.warn("STOMP CONNECT 缺少令牌");
            throw new MessagingException("缺少登录令牌");
        }
        TokenService.Identity identity = tokenService.verify(header.substring(BEARER.length()))
                .orElseThrow(() -> new MessagingException("令牌无效或已过期"));
        if (accountGuard != null && !accountGuard.isActive(identity.userId())) {
            throw new MessagingException("账号已被封禁");
        }
        if (accountGuard != null && !accountGuard.isTokenValid(identity.userId(), identity.issuedAtMillis())) {
            throw new MessagingException("登录已失效，请重新登录");
        }

        Map<String, Object> attributes = accessor.getSessionAttributes();
        if (attributes == null) {
            attributes = new HashMap<>();
            accessor.setSessionAttributes(attributes);
        }
        attributes.put("userId", identity.userId());
        attributes.put("nickname", identity.nickname());
        // 绑定 Principal，后续 /user/queue/hand 才能按用户投递
        accessor.setUser((java.security.Principal) () -> String.valueOf(identity.userId()));
        return message;
    }

    /**
     * STOMP 原生头在不同客户端实现里大小写不一致，统一按忽略大小写查找。
     */
    private String findAuthorization(StompHeaderAccessor accessor) {
        Map<String, List<String>> headers = accessor.toNativeHeaderMap();
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (AUTH_HEADER.equalsIgnoreCase(entry.getKey())) {
                List<String> values = entry.getValue();
                return values == null || values.isEmpty() ? null : values.get(0);
            }
        }
        return null;
    }
}
