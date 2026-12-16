package com.wz.slot;

import com.wz.score.game.rules.RoundRules;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Service
public class SlotService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    public static final String GAME_CODE = GameCodes.SLOT;
    private static final List<Integer> DEFAULT_PRESETS = List.of(10, 25, 50, 100, 250, 500, 1000);

    private final SlotEngine engine;
    private final SlotRepository slotRepository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private volatile CachedSlotEngine cachedEngine;

    private record CachedSlotEngine(int version, Object rulesValues, SlotEngine engine, double theoreticalRtp) {
    }

    public SlotService(SlotEngine engine, SlotRepository slotRepository,
                       GameCatalogRepository gameCatalogRepository,
                       CoinLedger coinLedger, SnowflakeIdGenerator idGenerator) {
        this.engine = engine;
        this.slotRepository = slotRepository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
    }

    private CachedSlotEngine resolveEngine(RoundRules.Snapshot rules) {
        CachedSlotEngine cached = this.cachedEngine;
        if (cached != null && cached.version() == rules.version()
                && java.util.Objects.equals(cached.rulesValues(), rules.values())) {
            return cached;
        }
        SlotEngine instance = rules.version() == 0 ? engine : new SlotEngine(rules);
        CachedSlotEngine next = new CachedSlotEngine(
                rules.version(), rules.values(), instance, instance.theoreticalRtp());
        this.cachedEngine = next;
        return next;
    }

    private SlotEngine configuredEngine(RoundRules.Snapshot rules) {
        return resolveEngine(rules).engine();
    }

    public SlotConfigView config() {
        GameConfig cfg = currentConfig();
        CachedSlotEngine resolved = resolveEngine(roundRules.current(GAME_CODE, cfg.maxPayout()));
        SlotEngine configured = resolved.engine();
        List<Integer> presets = buildPresets(cfg.minBet(), cfg.maxBet());
        List<PaytableItem> paytable = Arrays.stream(SlotSymbol.values())
                .map(s -> new PaytableItem(s.name(), s.label(), s.icon(), configured.weight(s), configured.payout3(s), configured.payout2(s)))
                .toList();
        return new SlotConfigView(
                cfg.gameCode(),
                cfg.name(),
                cfg.enabled() && !cfg.comingSoon(),
                cfg.minBet(),
                cfg.maxBet(),
                cfg.maxPayout(),
                SlotEngine.LINE_COUNT,
                resolved.theoreticalRtp(),
                presets,
                paytable,
                SlotEngine.paylines());
    }

    @Transactional
    public SlotSpinResponse spin(long userId, int betAmount, String clientReqId) {
        String reqId = normalizeReqId(clientReqId);
        if (reqId != null) {
            Optional<SlotSpinRecord> existing = slotRepository.findByUserAndReqId(userId, reqId);
            if (existing.isPresent()) {
                return SlotSpinResponse.from(existing.get());
            }
        }

        GameConfig cfg = currentConfig();
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "幸运老虎机暂未开放或正在维护");
        }
        if (betAmount < cfg.minBet() || betAmount > cfg.maxBet() || betAmount % SlotEngine.LINE_COUNT != 0) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "单局下注需在 " + cfg.minBet() + " ~ " + cfg.maxBet() + " 蛙币之间且为 5 的倍数");
        }

        long spinId = idGenerator.nextId();
        var rules = roundRules.start(GAME_CODE, spinId, cfg.maxPayout());
        SlotEngine.SpinOutcome outcome = configuredEngine(rules).spin(betAmount, rules.maxPayout());
        String remark = "幸运老虎机 下注 " + betAmount
                + (outcome.payoutAmount() > 0 ? " 中奖 " + outcome.payoutAmount() : "");
        int balanceAfter = coinLedger.betAndSettle(
                userId, betAmount, outcome.payoutAmount(), GAME_CODE, "slot:" + spinId, spinId, remark);

        int netAmount = outcome.payoutAmount() - betAmount;
        SlotSpinRecord record = new SlotSpinRecord(
                spinId,
                userId,
                reqId,
                betAmount,
                outcome.payoutAmount(),
                netAmount,
                outcome.totalMultiplier(),
                outcome.grid(),
                outcome.winLines(),
                outcome.serverSeed(),
                outcome.seedCommit(),
                balanceAfter,
                LocalDateTime.now());
        slotRepository.save(record);
        return SlotSpinResponse.from(record);
    }

    public List<SlotSpinResponse> history(long userId, int limit) {
        return slotRepository.recentByUser(userId, limit).stream()
                .map(SlotSpinResponse::from)
                .toList();
    }

    private GameConfig currentConfig() {
        return gameCatalogRepository.requireConfig(GAME_CODE);
    }

    private static List<Integer> buildPresets(int minBet, int maxBet) {
        List<Integer> presets = new ArrayList<>();
        for (int candidate : DEFAULT_PRESETS) {
            if (candidate >= minBet && candidate <= maxBet && candidate % SlotEngine.LINE_COUNT == 0) {
                presets.add(candidate);
            }
        }
        if (presets.isEmpty()) {
            int aligned = ((minBet + SlotEngine.LINE_COUNT - 1) / SlotEngine.LINE_COUNT) * SlotEngine.LINE_COUNT;
            if (aligned <= maxBet) {
                presets.add(aligned);
            }
        }
        return presets;
    }

    private static String normalizeReqId(String clientReqId) {
        if (clientReqId == null) {
            return null;
        }
        String trimmed = clientReqId.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        // 超长 reqId 用 SHA-256 生成 64 位十六进制键，避免简单截断导致不同请求碰撞
        if (trimmed.length() <= 64) {
            return trimmed;
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(trimmed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    public record PaytableItem(String code, String label, String icon, int weight, int payout3, int payout2) {
    }

    public record SlotConfigView(String gameCode, String name, boolean enabled,
                                 int minBet, int maxBet, int maxPayout, int lines,
                                 double theoreticalRtp, List<Integer> betPresets,
                                 List<PaytableItem> paytable, List<SlotEngine.PaylineInfo> paylines) {
    }

    public record SlotSpinResponse(String spinId, int betAmount, int payoutAmount, int netAmount,
                                   int multiplier, List<List<String>> grid,
                                   List<SlotEngine.WinLine> winLines, String serverSeed,
                                   String seedCommit, int balanceAfter, String createdAt) {

        public static SlotSpinResponse from(SlotSpinRecord record) {
            return new SlotSpinResponse(
                    String.valueOf(record.id()),
                    record.betAmount(),
                    record.payoutAmount(),
                    record.netAmount(),
                    record.multiplier(),
                    record.grid(),
                    record.winLines(),
                    record.serverSeed(),
                    record.seedCommit(),
                    record.balanceAfter(),
                    record.createdAt() == null ? null : record.createdAt().toString());
        }
    }
}
