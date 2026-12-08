package com.wz.score.recharge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 充值编排：签名下单、申请票据、验签回调、幂等发货并回执平台。
 * 订单金额和到账蛙币一律以站内档位为准，不信任回调金额。
 */
@Service
public class RechargeService {

    private static final Logger log = LoggerFactory.getLogger(RechargeService.class);
    private static final String CALLBACK_PATH = "/api/recharge/callback";
    private static final String NONCE_PREFIX = "wz:recharge:nonce:";
    private static final long MAX_SKEW_MS = 5 * 60 * 1000L;
    private static final int RAW_LIMIT = 60_000;

    private final RechargeProperties properties;
    private final RechargeRepository repository;
    private final PartnerClient partnerClient;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RechargeService(RechargeProperties properties, RechargeRepository repository,
                           PartnerClient partnerClient, CoinLedger coinLedger,
                           SnowflakeIdGenerator idGenerator, StringRedisTemplate redisTemplate) {
        this.properties = properties;
        this.repository = repository;
        this.partnerClient = partnerClient;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
        this.redisTemplate = redisTemplate;
    }

    public List<PackageView> packages() {
        if (!properties.isEnabled()) {
            return List.of();
        }
        return repository.packages().stream()
                .map(pkg -> new PackageView(pkg.code(), pkg.name(), pkg.priceFen(),
                        pkg.coin(), pkg.bonusCoin(), pkg.totalCoin()))
                .toList();
    }

    public CreateOrderResult createOrder(long userId, String packageCode) {
        if (!properties.isEnabled()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "充值功能暂未开放");
        }
        if (packageCode == null || packageCode.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择充值档位");
        }
        RechargePackage pkg = repository.packageByCode(packageCode.trim())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "充值档位不存在或已下架"));

        long id = idGenerator.nextId();
        String orderNo = "WZ" + id;
        repository.insertOrder(id, orderNo, userId, pkg.code(), pkg.priceFen(), pkg.totalCoin());
        try {
            PartnerClient.PartnerOrder platformOrder = partnerClient.createOrder(
                    String.valueOf(userId), orderNo, pkg.code(),
                    BigDecimal.valueOf(pkg.priceFen(), 2));
            repository.attachPartnerOrder(orderNo, platformOrder.orderNo());
            PartnerClient.TicketResult ticket = partnerClient.createTicket(
                    String.valueOf(userId), orderNo);
            repository.attachTicket(orderNo, ticket.ticket(), ticket.payUrl());
            return new CreateOrderResult(orderNo, ticket.payUrl(), pkg.priceFen(), pkg.totalCoin());
        } catch (RuntimeException e) {
            repository.markFailed(orderNo, truncate(e.getMessage()));
            throw e;
        }
    }

    @Transactional
    public void handleCallback(String rawBody, String partnerId, String timestamp,
                               String nonce, String signature) {
        if (!properties.isEnabled()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "充值功能未开启");
        }
        if (isBlank(rawBody) || isBlank(partnerId) || isBlank(timestamp)
                || isBlank(nonce) || isBlank(signature)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "缺少合作方签名请求头或回调内容");
        }
        if (!properties.getAppId().equals(partnerId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "合作方 ID 不匹配");
        }
        long requestTime;
        try {
            requestTime = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "时间戳格式不正确");
        }
        if (Math.abs(System.currentTimeMillis() - requestTime) > MAX_SKEW_MS) {
            throw new BizException(ErrorCode.FORBIDDEN, "回调时间戳已过期");
        }
        Boolean firstSeen = redisTemplate.opsForValue().setIfAbsent(
                NONCE_PREFIX + partnerId + ":" + nonce, "1", Duration.ofMinutes(5));
        if (!Boolean.TRUE.equals(firstSeen)) {
            throw new BizException(ErrorCode.FORBIDDEN, "重复的签名随机串");
        }
        if (!PartnerSignature.verify(properties.getAppSecret(), "POST", callbackPath(),
                timestamp, nonce, rawBody, signature)) {
            throw new BizException(ErrorCode.FORBIDDEN, "回调签名校验失败");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "回调内容不是合法 JSON");
        }
        String eventType = text(root, "eventType");
        String eventId = text(root, "eventId");
        String platformOrderNo = text(root, "orderNo");
        String partnerOrderNo = text(root, "partnerOrderNo");
        String externalUserId = text(root, "externalUserId");
        String packageCode = text(root, "packageCode");
        if (eventType == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "回调缺少事件类型");
        }

        RechargeOrder order = findOrder(partnerOrderNo, platformOrderNo);
        if (externalUserId != null && !externalUserId.equals(String.valueOf(order.userId()))) {
            throw new BizException(ErrorCode.FORBIDDEN, "回调用户与订单不一致");
        }
        if (packageCode != null && !packageCode.equals(order.packageCode())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "回调档位与订单不一致");
        }
        JsonNode amountNode = root.get("amount");
        if (amountNode != null && !amountNode.isNull()) {
            BigDecimal amount = amountNode.decimalValue();
            BigDecimal expected = BigDecimal.valueOf(order.amountFen(), 2);
            if (amount.compareTo(expected) != 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "回调金额与订单不一致");
            }
        }

        if ("ORDER_CANCELLED".equals(eventType)) {
            repository.markClosed(order.orderNo(), truncate(rawBody));
            return;
        }
        if (!"PAYMENT_SUCCEEDED".equals(eventType)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "未知的充值事件: " + eventType);
        }

        if ("PAID".equals(order.status())) {
            partnerClient.delivery(platformOrderNo, true, null);
            return;
        }
        int updated = repository.markPaid(order.orderNo(), platformOrderNo, eventId, truncate(rawBody));
        if (updated == 0) {
            RechargeOrder latest = repository.findByOrderNo(order.orderNo()).orElseThrow();
            if ("PAID".equals(latest.status())) {
                partnerClient.delivery(platformOrderNo, true, null);
                return;
            }
            throw new BizException(ErrorCode.ILLEGAL_STATE, "充值订单状态更新失败");
        }
        int balance = coinLedger.recharge(order.userId(), order.id(), order.coin(),
                "充值订单 " + order.orderNo());
        partnerClient.delivery(platformOrderNo, true, null);
        log.info("充值到账 order={} platformOrder={} user={} coin={} balance={}",
                order.orderNo(), platformOrderNo, order.userId(), order.coin(), balance);
    }

    public List<OrderView> myOrders(long userId) {
        return repository.recentByUser(userId, 20).stream()
                .map(order -> new OrderView(order.orderNo(), order.packageCode(), order.amountFen(),
                        order.coin(), order.status(), order.createdAt(), order.paidAt()))
                .toList();
    }

    private RechargeOrder findOrder(String partnerOrderNo, String platformOrderNo) {
        if (!isBlank(partnerOrderNo)) {
            var found = repository.findByOrderNo(partnerOrderNo);
            if (found.isPresent()) {
                return found.get();
            }
        }
        if (!isBlank(platformOrderNo)) {
            return repository.findByPartnerOrderNo(platformOrderNo)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "充值订单不存在"));
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "回调缺少订单号");
    }

    private String callbackPath() {
        try {
            String path = URI.create(properties.getCallbackUrl()).getPath();
            return path == null || path.isBlank() ? CALLBACK_PATH : path;
        } catch (RuntimeException e) {
            return CALLBACK_PATH;
        }
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= RAW_LIMIT ? value : value.substring(0, RAW_LIMIT);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public record PackageView(String code, String name, int priceFen, int coin,
                              int bonusCoin, int totalCoin) {
    }

    public record CreateOrderResult(String orderNo, String payUrl, int priceFen, int coin) {
    }

    public record OrderView(String orderNo, String packageCode, int amountFen, int coin,
                            String status, LocalDateTime createdAt, LocalDateTime paidAt) {
    }
}
