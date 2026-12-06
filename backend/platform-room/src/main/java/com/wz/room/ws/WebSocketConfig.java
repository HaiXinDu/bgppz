package com.wz.room.ws;

import com.wz.common.auth.AccountGuard;
import com.wz.common.auth.TokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.Arrays;

/**
 * STOMP 端点。原生 WS 走 /ws，SockJS 降级走 /ws-sockjs。
 * 客户端上行统一前缀 /app，下行订阅 /topic 与 /queue。
 * 允许来源通过 platform.room.allowed-origins 配置，生产环境必须显式列出前端域名。
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final ObjectProvider<TokenService> tokenServiceProvider;
    private final ObjectProvider<AccountGuard> accountGuardProvider;
    private final String[] allowedOrigins;

    public WebSocketConfig(ObjectProvider<TokenService> tokenServiceProvider,
                           ObjectProvider<AccountGuard> accountGuardProvider,
                           @Value("${platform.room.allowed-origins}") String allowedOrigins) {
        this.tokenServiceProvider = tokenServiceProvider;
        this.accountGuardProvider = accountGuardProvider;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOriginPatterns(allowedOrigins);
        registry.addEndpoint("/ws-sockjs").setAllowedOriginPatterns(allowedOrigins).withSockJS();
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        tokenServiceProvider.ifAvailable(service ->
                registration.interceptors(new StompAuthInterceptor(service, accountGuardProvider.getIfAvailable())));
    }
}
