package com.wz.score.recharge;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 合作方充值平台配置。密钥只从环境变量读取，不写入代码或日志。
 */
@Component
@ConfigurationProperties(prefix = "platform.recharge")
public class RechargeProperties {

    private boolean enabled = false;
    private boolean manualEnabled = true;
    private boolean customEnabled = true;
    private int customMinFen = 100;
    private int customMaxFen = 1_000_000;
    private String apiBaseUrl = "http://10.1.16.29:5173";
    private String payBaseUrl = "http://10.1.16.29:5173";
    private String appId = "";
    private String appSecret = "";
    private String callbackUrl = "http://127.0.0.1:8081/api/recharge/callback";
    private String returnUrl = "http://127.0.0.1:5173/#/recharge";
    private int timeoutMs = 5000;

    @PostConstruct
    void validate() {
        if (enabled && (isBlank(appId) || isBlank(appSecret))) {
            throw new IllegalStateException("充值已开启，但缺少 PARTNER_APP_ID 或 PARTNER_APP_SECRET");
        }
        if (customEnabled && (customMinFen <= 0 || customMaxFen < customMinFen)) {
            throw new IllegalStateException("自定义充值金额区间配置不合法");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isManualEnabled() {
        return manualEnabled;
    }

    public void setManualEnabled(boolean manualEnabled) {
        this.manualEnabled = manualEnabled;
    }

    public boolean isCustomEnabled() {
        return customEnabled;
    }

    public void setCustomEnabled(boolean customEnabled) {
        this.customEnabled = customEnabled;
    }

    public int getCustomMinFen() {
        return customMinFen;
    }

    public void setCustomMinFen(int customMinFen) {
        this.customMinFen = customMinFen;
    }

    public int getCustomMaxFen() {
        return customMaxFen;
    }

    public void setCustomMaxFen(int customMaxFen) {
        this.customMaxFen = customMaxFen;
    }

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public String getPayBaseUrl() {
        return payBaseUrl;
    }

    public void setPayBaseUrl(String payBaseUrl) {
        this.payBaseUrl = payBaseUrl;
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getAppSecret() {
        return appSecret;
    }

    public void setAppSecret(String appSecret) {
        this.appSecret = appSecret;
    }

    public String getCallbackUrl() {
        return callbackUrl;
    }

    public void setCallbackUrl(String callbackUrl) {
        this.callbackUrl = callbackUrl;
    }

    public String getReturnUrl() {
        return returnUrl;
    }

    public void setReturnUrl(String returnUrl) {
        this.returnUrl = returnUrl;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(int timeoutMs) {
        this.timeoutMs = timeoutMs;
    }
}
