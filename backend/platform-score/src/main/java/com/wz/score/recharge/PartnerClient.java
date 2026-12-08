package com.wz.score.recharge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 合作方充值平台客户端，按《合作游戏接入接口文档 v1.0》实现签名和主要接口。
 */
@Component
public class PartnerClient {

    static final String TICKET_PATH = "/api/partner/auth/ticket";
    static final String ORDER_PATH = "/api/partner/orders";
    static final String DELIVERY_PATH = "/api/partner/delivery";

    private static final Logger log = LoggerFactory.getLogger(PartnerClient.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final ProxySelector DIRECT = new ProxySelector() {
        @Override
        public List<Proxy> select(URI uri) {
            return List.of(Proxy.NO_PROXY);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
        }
    };

    private final RechargeProperties properties;
    private final HttpClient httpClient;

    public PartnerClient(RechargeProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .proxy(DIRECT)
                .connectTimeout(Duration.ofMillis(properties.getTimeoutMs()))
                .build();
    }

    /**
     * 申请一次性跳转票据，返回平台充值页的相对或绝对地址。
     */
    public TicketResult createTicket(String externalUserId, String partnerOrderNo) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("externalUserId", externalUserId);
        payload.put("partnerOrderNo", partnerOrderNo);
        String response = post(TICKET_PATH, toJson(payload));
        JsonNode root = parse(response);
        String ticket = text(root, "ticket");
        String payUrl = text(root, "payUrl");
        if (ticket == null) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "充值平台未返回登录票据");
        }
        if (payUrl == null || payUrl.isBlank()) {
            payUrl = "/recharge?ticket=" + ticket + "&appId=" + properties.getAppId();
        }
        String absolute = payUrl.startsWith("http://") || payUrl.startsWith("https://")
                ? payUrl
                : properties.getPayBaseUrl().replaceAll("/+$", "")
                + (payUrl.startsWith("/") ? payUrl : "/" + payUrl);
        return new TicketResult(ticket, absolute);
    }

    /**
     * 服务端下单，固定档位并拿到平台订单号。
     */
    public PartnerOrder createOrder(String externalUserId, String partnerOrderNo,
                                    String packageCode, BigDecimal amountYuan) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("partnerOrderNo", partnerOrderNo);
        payload.put("externalUserId", externalUserId);
        payload.put("packageCode", packageCode);
        payload.put("amount", amountYuan.setScale(2, java.math.RoundingMode.HALF_UP));
        String response = post(ORDER_PATH, toJson(payload));
        JsonNode data = parse(response).path("data");
        String orderNo = text(data, "orderNo");
        if (orderNo == null) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "充值平台未返回订单号");
        }
        return new PartnerOrder(orderNo, text(data, "status"));
    }

    /**
     * 发货回执。失败只记录日志，不阻断本地加币。
     */
    public void delivery(String platformOrderNo, boolean success, String reason) {
        if (platformOrderNo == null || platformOrderNo.isBlank()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", platformOrderNo);
        payload.put("success", success);
        if (reason != null && !reason.isBlank()) {
            payload.put("reason", reason);
        }
        try {
            post(DELIVERY_PATH, toJson(payload));
        } catch (RuntimeException e) {
            log.warn("充值发货回执失败 order={}: {}", platformOrderNo, e.getMessage());
        }
    }

    private String post(String path, String body) {
        String timestamp = String.valueOf(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String signature = PartnerSignature.sign(properties.getAppSecret(), "POST", path,
                timestamp, nonce, body);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                .header("Content-Type", "application/json;charset=UTF-8")
                .header("X-Partner-Id", properties.getAppId())
                .header("X-Timestamp", timestamp)
                .header("X-Nonce", nonce)
                .header("X-Signature", signature)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("充值平台接口失败 path={} status={}", path, response.statusCode());
                throw new BizException(ErrorCode.ILLEGAL_STATE,
                        "充值平台接口失败（HTTP " + response.statusCode() + "）");
            }
            return response.body();
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("请求充值平台失败 path={}: {} - {}", path, e.getClass().getSimpleName(), e.getMessage());
            throw new BizException(ErrorCode.INTERNAL, "充值平台暂时不可用，请稍后重试");
        }
    }

    private String baseUrl() {
        return properties.getApiBaseUrl().replaceAll("/+$", "");
    }

    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL, "充值请求序列化失败");
        }
    }

    private static JsonNode parse(String body) {
        try {
            return JSON.readTree(body);
        } catch (Exception e) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "充值平台返回内容不是合法 JSON");
        }
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }

    public record TicketResult(String ticket, String payUrl) {
    }

    public record PartnerOrder(String orderNo, String status) {
    }
}
