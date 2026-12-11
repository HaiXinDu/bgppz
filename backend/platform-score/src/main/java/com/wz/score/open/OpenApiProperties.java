package com.wz.score.open;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 开放充值配置：platform.open-api.enabled 与 apps.{appId}.secret/name。
 * 密钥只放在环境变量或外部配置中，不写入代码和日志。
 */
@Component
@ConfigurationProperties(prefix = "platform.open-api")
public class OpenApiProperties {

    private boolean enabled = false;
    private Map<String, App> apps = new LinkedHashMap<>();

    @PostConstruct
    void validate() {
        if (!enabled) {
            return;
        }
        if (apps.isEmpty()) {
            throw new IllegalStateException("开放充值已开启，但未配置任何合作方");
        }
        for (Map.Entry<String, App> entry : apps.entrySet()) {
            String appId = entry.getKey();
            App app = entry.getValue();
            if (appId == null || appId.isBlank()) {
                throw new IllegalStateException("开放充值合作方 appId 不能为空");
            }
            if (app == null || app.getSecret() == null || app.getSecret().isBlank()) {
                throw new IllegalStateException("开放充值合作方 " + appId + " 缺少 secret");
            }
            if (app.getSecret().trim().length() < 16) {
                throw new IllegalStateException("开放充值合作方 " + appId + " 的 secret 至少 16 位");
            }
        }
    }

    public App app(String appId) {
        return appId == null ? null : apps.get(appId);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Map<String, App> getApps() {
        return apps;
    }

    public void setApps(Map<String, App> apps) {
        this.apps = apps == null ? new LinkedHashMap<>() : apps;
    }

    public static class App {

        private String name = "";
        private String secret = "";

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name == null ? "" : name;
        }

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret == null ? "" : secret;
        }
    }
}
