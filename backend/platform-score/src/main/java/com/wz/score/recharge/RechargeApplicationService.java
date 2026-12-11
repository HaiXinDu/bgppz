package com.wz.score.recharge;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 站内手工充值：玩家提交申请并同意协议，后台人工审核通过后才发放蛙币。
 * 申请金额与到账蛙币全部取提交时的档位快照，审核时不允许修改。
 */
@Service
public class RechargeApplicationService {

    private static final int MAX_PENDING = 3;
    private static final Set<String> STATUSES =
            Set.of("PENDING", "APPROVED", "REJECTED", "CANCELLED");

    private final RechargeProperties properties;
    private final RechargeRepository packageRepository;
    private final RechargeApplicationRepository applicationRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;

    public RechargeApplicationService(RechargeProperties properties,
                                      RechargeRepository packageRepository,
                                      RechargeApplicationRepository applicationRepository,
                                      CoinLedger coinLedger,
                                      SnowflakeIdGenerator idGenerator) {
        this.properties = properties;
        this.packageRepository = packageRepository;
        this.applicationRepository = applicationRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
    }

    public ManualConfig config() {
        List<PackageView> packages = properties.isManualEnabled()
                ? packageRepository.packages().stream()
                .map(pkg -> new PackageView(pkg.code(), pkg.name(), pkg.priceFen(),
                        pkg.coin(), pkg.bonusCoin(), pkg.totalCoin()))
                .toList()
                : List.of();
        return new ManualConfig(properties.isManualEnabled(), RechargeAgreement.VERSION,
                RechargeAgreement.TITLE, RechargeAgreement.TEXT,
                properties.isCustomEnabled(), properties.getCustomMinFen(),
                properties.getCustomMaxFen(), packages);
    }

    public ApplyResult apply(long userId, String packageCode, boolean agreed, String remark) {
        return apply(userId, packageCode, null, agreed, remark);
    }

    public ApplyResult apply(long userId, String packageCode, Integer customAmountFen,
                             boolean agreed, String remark) {
        if (!properties.isManualEnabled()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "充值功能暂未开放");
        }
        if (!agreed) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "请先阅读并同意《" + RechargeAgreement.TITLE + "》");
        }
        boolean hasPackage = packageCode != null && !packageCode.isBlank();
        boolean hasCustom = customAmountFen != null;
        if (hasPackage && hasCustom) {
            throw new BizException(ErrorCode.BAD_REQUEST, "档位和自定义金额只能选一个");
        }
        if (!hasPackage && !hasCustom) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择充值档位或填写自定义金额");
        }

        RechargePackage pkg = null;
        int customFen = 0;
        if (hasPackage) {
            pkg = packageRepository.packageByCode(packageCode.trim())
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "充值档位不存在或已下架"));
        } else {
            customFen = RechargeCustom.validate(properties, customAmountFen);
        }
        if (applicationRepository.countPending(userId) >= MAX_PENDING) {
            throw new BizException(ErrorCode.ILLEGAL_STATE,
                    "你已有 " + MAX_PENDING + " 笔待审核的充值申请，请等待处理后再提交");
        }

        long id = idGenerator.nextId();
        String applyNo = "WZA" + id;
        if (pkg != null) {
            applicationRepository.insert(id, applyNo, userId, pkg, RechargeAgreement.VERSION, remark);
        } else {
            applicationRepository.insertCustom(id, applyNo, userId, customFen,
                    RechargeAgreement.VERSION, remark);
        }
        RechargeApplication saved = applicationRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL, "充值申请保存失败"));
        return new ApplyResult(saved.applyNo(), saved.packageName(), saved.amountFen(),
                saved.coin(), saved.status(), saved.createdAt());
    }

    public List<ApplicationView> myApplications(long userId) {
        return applicationRepository.recentByUser(userId, 20).stream()
                .map(app -> new ApplicationView(app.applyNo(), app.packageCode(), app.packageName(),
                        app.amountFen(), app.coin(), app.status(), app.remark(), app.reviewRemark(),
                        app.reviewer(), app.reviewedAt(), app.createdAt()))
                .toList();
    }

    @Transactional
    public ReviewResult approve(long id, String reviewer, String remark) {
        RechargeApplication app = require(id);
        if ("APPROVED".equals(app.status())) {
            return new ReviewResult(app.userId(), app.applyNo(), app.status(), app.coin(),
                    coinLedger.balanceOf(app.userId()));
        }
        if (!"PENDING".equals(app.status())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "该申请已处理，不能重复审核");
        }
        int updated = applicationRepository.approve(id, reviewer, remark);
        if (updated == 0) {
            RechargeApplication latest = require(id);
            if ("APPROVED".equals(latest.status())) {
                return new ReviewResult(latest.userId(), latest.applyNo(), latest.status(),
                        latest.coin(), coinLedger.balanceOf(latest.userId()));
            }
            throw new BizException(ErrorCode.ILLEGAL_STATE, "申请状态已变化，请刷新后重试");
        }
        int balance = coinLedger.recharge(app.userId(), app.id(), app.coin(),
                "充值申请 " + app.applyNo());
        return new ReviewResult(app.userId(), app.applyNo(), "APPROVED", app.coin(), balance);
    }

    @Transactional
    public ReviewResult reject(long id, String reviewer, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请填写拒绝原因");
        }
        RechargeApplication app = require(id);
        if ("REJECTED".equals(app.status())) {
            return new ReviewResult(app.userId(), app.applyNo(), app.status(), 0,
                    coinLedger.balanceOf(app.userId()));
        }
        if (!"PENDING".equals(app.status())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "该申请已处理，不能重复审核");
        }
        int updated = applicationRepository.reject(id, reviewer, reason);
        if (updated == 0) {
            RechargeApplication latest = require(id);
            if ("REJECTED".equals(latest.status())) {
                return new ReviewResult(latest.userId(), latest.applyNo(), latest.status(), 0,
                        coinLedger.balanceOf(latest.userId()));
            }
            throw new BizException(ErrorCode.ILLEGAL_STATE, "申请状态已变化，请刷新后重试");
        }
        return new ReviewResult(app.userId(), app.applyNo(), "REJECTED", 0,
                coinLedger.balanceOf(app.userId()));
    }

    public AdminPage adminPage(String status, String keyword, int limit, int offset) {
        String safeStatus = normalizeStatus(status);
        String safeKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        int safeLimit = Math.max(1, Math.min(limit, 100));
        int safeOffset = Math.max(0, offset);
        List<RechargeApplicationRepository.AdminApplicationRow> items =
                applicationRepository.adminRows(safeStatus, safeKeyword, safeLimit, safeOffset);
        Summary summary = new Summary(
                applicationRepository.countByStatus("PENDING"),
                applicationRepository.countReviewedToday("APPROVED"),
                applicationRepository.countReviewedToday("REJECTED"),
                applicationRepository.sumCoinReviewedToday("APPROVED"),
                applicationRepository.count(null, null));
        return new AdminPage(items, applicationRepository.count(safeStatus, safeKeyword), summary);
    }

    private RechargeApplication require(long id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "充值申请不存在"));
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String value = status.trim().toUpperCase();
        if (!STATUSES.contains(value)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "未知的申请状态");
        }
        return value;
    }

    public record PackageView(String code, String name, int priceFen, int coin,
                              int bonusCoin, int totalCoin) {
    }

    public record ManualConfig(boolean enabled, String agreementVersion, String agreementTitle,
                               String agreementText, boolean customEnabled, int customMinFen,
                               int customMaxFen, List<PackageView> packages) {
    }

    public record ApplyResult(String applyNo, String packageName, int amountFen, int coin,
                              String status, LocalDateTime createdAt) {
    }

    public record ApplicationView(String applyNo, String packageCode, String packageName,
                                  int amountFen, int coin, String status, String remark,
                                  String reviewRemark, String reviewer, LocalDateTime reviewedAt,
                                  LocalDateTime createdAt) {
    }

    public record ReviewResult(long userId, String applyNo, String status, int coin, int balance) {
    }

    public record Summary(int pending, int approvedToday, int rejectedToday, int coinToday,
                          int total) {
    }

    public record AdminPage(List<RechargeApplicationRepository.AdminApplicationRow> items,
                            int total, Summary summary) {
    }
}
