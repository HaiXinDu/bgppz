package com.wz.score.open;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.open.OpenApiUserRepository.OpenUser;
import com.wz.score.recharge.RechargeCustom;
import com.wz.score.recharge.RechargePackage;
import com.wz.score.recharge.RechargeProperties;
import com.wz.score.recharge.RechargeRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;

/**
 * 开放充值：第三方平台绑定站内用户，支付成功后调用发货接口加蛙币。
 * 到账蛙币只取站内档位快照，不信任合作方传入的金额或币数。
 */
@Service
public class OpenApiService {

    private final OpenApiUserRepository userRepository;
    private final OpenApiBindingRepository bindingRepository;
    private final OpenApiOrderRepository orderRepository;
    private final RechargeRepository packageRepository;
    private final RechargeProperties rechargeProperties;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;

    public OpenApiService(OpenApiUserRepository userRepository,
                          OpenApiBindingRepository bindingRepository,
                          OpenApiOrderRepository orderRepository,
                          RechargeRepository packageRepository,
                          RechargeProperties rechargeProperties,
                          CoinLedger coinLedger,
                          SnowflakeIdGenerator idGenerator) {
        this.userRepository = userRepository;
        this.bindingRepository = bindingRepository;
        this.orderRepository = orderRepository;
        this.packageRepository = packageRepository;
        this.rechargeProperties = rechargeProperties;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
    }

    public List<PackageView> packages() {
        return packageRepository.packages().stream()
                .map(pkg -> new PackageView(pkg.code(), pkg.name(), pkg.priceFen(),
                        pkg.coin(), pkg.bonusCoin(), pkg.totalCoin()))
                .toList();
    }

    public CustomConfig customConfig() {
        return new CustomConfig(rechargeProperties.isCustomEnabled(),
                rechargeProperties.getCustomMinFen(), rechargeProperties.getCustomMaxFen(), 1);
    }

    public BindResult bind(String appId, BindCommand command) {
        if (command == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        String externalUserId = requireText(command.externalUserId(), "externalUserId", 128);
        OpenUser user = resolveUser(command);
        Optional<OpenApiBindingRepository.Binding> existing =
                bindingRepository.find(appId, externalUserId);
        if (existing.isPresent()) {
            if (existing.get().userId() != user.id()) {
                throw new BizException(ErrorCode.CONFLICT, "该外部账号已绑定其他站内用户");
            }
            return bindResult(externalUserId, user);
        }
        try {
            bindingRepository.insert(idGenerator.nextId(), appId, externalUserId, user.id());
        } catch (DuplicateKeyException e) {
            OpenApiBindingRepository.Binding latest = bindingRepository.find(appId, externalUserId)
                    .orElseThrow(() -> new BizException(ErrorCode.CONFLICT, "绑定冲突，请重试"));
            if (latest.userId() != user.id()) {
                throw new BizException(ErrorCode.CONFLICT, "该外部账号已绑定其他站内用户");
            }
        }
        return bindResult(externalUserId, user);
    }

    public BalanceResult balance(String appId, String externalUserId) {
        String external = requireText(externalUserId, "externalUserId", 128);
        OpenApiBindingRepository.Binding binding = binding(appId, external);
        OpenUser user = user(binding.userId());
        return new BalanceResult(external, String.valueOf(user.id()), user.username(),
                user.nickname(), user.coin());
    }

    @Transactional
    public DeliverResult deliver(String appId, DeliverCommand command) {
        if (command == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        String externalUserId = requireText(command.externalUserId(), "externalUserId", 128);
        String partnerOrderNo = requireOrderNo(command.partnerOrderNo());
        if (command.paidAmountFen() != null && command.paidAmountFen() < 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "paidAmountFen 不能为负数");
        }
        LocalDateTime partnerPaidAt = parsePaidAt(command.paidAt());
        PackageSpec spec = resolvePackage(command.packageCode(), command.customAmountFen());

        OpenApiBindingRepository.Binding binding = binding(appId, externalUserId);
        OpenUser user = user(binding.userId());

        long id = idGenerator.nextId();
        String orderNo = "OP" + id;
        LocalDateTime now = LocalDateTime.now();
        try {
            orderRepository.insert(id, orderNo, appId, partnerOrderNo, externalUserId, user.id(),
                    spec.code(), spec.name(), spec.amountFen(), command.paidAmountFen(),
                    spec.coin(), partnerPaidAt, now);
        } catch (DuplicateKeyException e) {
            OpenApiOrderRepository.OpenOrder existing = orderRepository
                    .findByPartnerOrderNoForUpdate(appId, partnerOrderNo)
                    .orElseThrow(() -> new BizException(ErrorCode.CONFLICT, "合作方订单号已存在"));
            if (!matches(existing, user.id(), externalUserId, spec)) {
                throw new BizException(ErrorCode.CONFLICT, "合作方订单号已被使用");
            }
            return deliverResult(existing, coinLedger.balanceOf(user.id()));
        }

        int balance = coinLedger.recharge(user.id(), id, spec.coin(),
                "开放平台充值 " + appId + " " + partnerOrderNo);
        return new DeliverResult(orderNo, partnerOrderNo, String.valueOf(user.id()), spec.code(),
                spec.coin(), balance, "PAID", now);
    }

    public OrderView order(String appId, String partnerOrderNo) {
        String no = requireOrderNo(partnerOrderNo);
        OpenApiOrderRepository.OpenOrder order = orderRepository
                .findByPartnerOrderNo(appId, no)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
        return orderView(order);
    }

    private OpenUser resolveUser(BindCommand command) {
        String userId = command.userId() == null ? null : command.userId().trim();
        String username = command.username() == null ? null : command.username().trim();
        if (userId != null && !userId.isEmpty()) {
            long id;
            try {
                id = Long.parseLong(userId);
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "userId 格式不正确");
            }
            OpenUser user = user(id);
            if (username != null && !username.isEmpty() && !username.equals(user.username())) {
                throw new BizException(ErrorCode.BAD_REQUEST, "userId 与 username 不一致");
            }
            return user;
        }
        if (username != null && !username.isEmpty()) {
            return userRepository.findByUsername(username)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "站内用户不存在"));
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "username 或 userId 至少提供一个");
    }

    private OpenApiBindingRepository.Binding binding(String appId, String externalUserId) {
        return bindingRepository.find(appId, externalUserId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND,
                        "用户未绑定，请先调用绑定接口"));
    }

    private OpenUser user(long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "站内用户不存在"));
    }

    private RechargePackage packageOf(String packageCode) {
        return packageRepository.packageByCode(packageCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "充值档位不存在或已下架"));
    }

    private PackageSpec resolvePackage(String packageCode, Integer customAmountFen) {
        boolean hasPackage = packageCode != null && !packageCode.isBlank();
        boolean hasCustom = customAmountFen != null;
        if (hasPackage && hasCustom) {
            throw new BizException(ErrorCode.BAD_REQUEST, "packageCode 和 customAmountFen 只能选一个");
        }
        if (hasPackage) {
            RechargePackage pkg = packageOf(packageCode.trim());
            return new PackageSpec(pkg.code(), pkg.name(), pkg.priceFen(), pkg.totalCoin());
        }
        if (hasCustom) {
            int amountFen = RechargeCustom.validate(rechargeProperties, customAmountFen);
            return new PackageSpec(RechargeCustom.PACKAGE_CODE, RechargeCustom.PACKAGE_NAME,
                    amountFen, amountFen);
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "packageCode 或 customAmountFen 至少提供一个");
    }

    private static boolean matches(OpenApiOrderRepository.OpenOrder order, long userId,
                                   String externalUserId, PackageSpec spec) {
        if (order.userId() != userId
                || !externalUserId.equals(order.externalUserId())
                || !spec.code().equals(order.packageCode())) {
            return false;
        }
        return !RechargeCustom.PACKAGE_CODE.equals(spec.code()) || order.amountFen() == spec.amountFen();
    }

    private static BindResult bindResult(String externalUserId, OpenUser user) {
        return new BindResult(externalUserId, String.valueOf(user.id()), user.username(),
                user.nickname(), user.coin());
    }

    private static DeliverResult deliverResult(OpenApiOrderRepository.OpenOrder order, int balance) {
        return new DeliverResult(order.orderNo(), order.partnerOrderNo(),
                String.valueOf(order.userId()), order.packageCode(), order.coin(), balance,
                order.status(), order.paidAt());
    }

    private static OrderView orderView(OpenApiOrderRepository.OpenOrder order) {
        return new OrderView(order.orderNo(), order.partnerOrderNo(), order.externalUserId(),
                String.valueOf(order.userId()), order.packageCode(), order.amountFen(),
                order.paidAmountFen(), order.coin(), order.status(), order.partnerPaidAt(),
                order.paidAt(), order.createdAt());
    }

    private static String requireText(String value, String field, int max) {
        if (value == null || value.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, field + " 不能为空");
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new BizException(ErrorCode.BAD_REQUEST, field + " 过长");
        }
        return trimmed;
    }

    private static String requireOrderNo(String value) {
        String no = requireText(value, "partnerOrderNo", 64);
        if (!no.matches("[A-Za-z0-9._-]+")) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "partnerOrderNo 只能包含字母、数字、点、下划线、连字符");
        }
        return no;
    }

    private static LocalDateTime parsePaidAt(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value.trim().replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "paidAt 格式应为 yyyy-MM-ddTHH:mm:ss");
        }
    }

    public record PackageView(String code, String name, int priceFen, int coin,
                              int bonusCoin, int totalCoin) {
    }

    public record CustomConfig(boolean enabled, int minFen, int maxFen, int coinPerFen) {
    }

    public record BindCommand(String externalUserId, String username, String userId) {
    }

    public record BindResult(String externalUserId, String userId, String username,
                             String nickname, int coin) {
    }

    public record BalanceResult(String externalUserId, String userId, String username,
                                String nickname, int coin) {
    }

    public record DeliverCommand(String externalUserId, String partnerOrderNo, String packageCode,
                                 Integer customAmountFen, Integer paidAmountFen, String paidAt) {
    }

    public record DeliverResult(String orderNo, String partnerOrderNo, String userId,
                                String packageCode, int coin, int balance, String status,
                                LocalDateTime paidAt) {
    }

    public record OrderView(String orderNo, String partnerOrderNo, String externalUserId,
                            String userId, String packageCode, int amountFen, Integer paidAmountFen,
                            int coin, String status, LocalDateTime partnerPaidAt,
                            LocalDateTime paidAt, LocalDateTime createdAt) {
    }

    private record PackageSpec(String code, String name, int amountFen, int coin) {
    }
}
