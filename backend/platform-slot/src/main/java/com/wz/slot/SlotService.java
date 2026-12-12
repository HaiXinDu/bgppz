package com.wz.slot;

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

    public static final String GAME_CODE = GameCodes.SLOT;
    private static final List<Integer> DEFAULT_PRESETS = List.of(10, 25, 50, 100, 250, 500, 1000);

    private final SlotEngine engine;
    private final SlotRepository slotRepository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;

    public SlotService(SlotEngine engine, SlotRepository slotRepository,
                       GameCatalogRepository gameCatalogRepository,
                       CoinLedger coinLedger, SnowflakeIdGenerator idGenerator) {
        this.engine = engine;
        this.slotRepository = slotRepository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
    }

    public SlotConfigView config() {
        GameConfig cfg = currentConfig();
        List<Integer> presets = buildPresets(cfg.minBet(), cfg.maxBet());
        List<PaytableItem> paytable = Arrays.stream(SlotSymbol.values())
                .map(s -> new PaytableItem(s.name(), s.label(), s.icon(), s.weight(), s.payout3(), s.payout2()))
                .toList();
        return new SlotConfigView(
                cfg.gameCode(),
                cfg.name(),
                cfg.enabled() && !cfg.comingSoon(),
                cfg.minBet(),
                cfg.maxBet(),
                cfg.maxPayout(),
                SlotEngine.LINE_COUNT,
                SlotEngine.THEORETICAL_RTP,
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

        SlotEngine.SpinOutcome outcome = engine.spin(betAmount, cfg.maxPayout());
        long spinId = idGenerator.nextId();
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
        return gameCatalogRepository.findByCode(GAME_CODE)
                .orElse(new GameConfig(GAME_CODE, "幸运老虎机", "SLOT", "/games/slot",
                        "3×3 五线经典老虎机", true, false, 10, 500, 100000, 20, null));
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
        return trimmed.length() <= 64 ? trimmed : trimmed.substring(0, 64);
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
