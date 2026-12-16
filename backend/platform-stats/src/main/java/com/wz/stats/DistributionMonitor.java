package com.wz.stats;

import com.wz.common.id.SnowflakeIdGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 分布监控：每天比对每个活跃用户的手牌期望胜率分布与平台基线。
 * p 值低于阈值说明该用户拿到的牌系统性偏强，需要人工核查。
 */
@Service
public class DistributionMonitor {

    private static final Logger log = LoggerFactory.getLogger(DistributionMonitor.class);
    private static final int WINDOW_DAYS = 7;
    /**
     * 冷启动阈值：10 局即可参与检测，低于 30 局的判定在后台标记为「初步」。
     * 样本再少就没有统计意义，宁可先观察也不漏掉明显异常。
     */
    private static final int MIN_SAMPLES = 10;
    private static final int CONFIDENT_SAMPLES = 30;
    private static final int GLOBAL_SAMPLE_CAP = 5000;
    private static final double ALERT_P = 0.01;

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;

    public DistributionMonitor(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, new SnowflakeIdGenerator(1, 1));
    }

    @Autowired
    public DistributionMonitor(JdbcTemplate jdbcTemplate, ObjectProvider<SnowflakeIdGenerator> idGenerator) {
        this(jdbcTemplate, idGenerator.getIfAvailable(() -> new SnowflakeIdGenerator(1, 1)));
    }

    private DistributionMonitor(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void scheduledRun() {
        int alerts = run();
        log.info("分布监控完成，新增告警 {} 条", alerts);
    }

    public int run() {
        Timestamp since = Timestamp.valueOf(LocalDateTime.now().minusDays(WINDOW_DAYS));
        int alerts = 0;

        for (String mode : List.of("CLASSIC", "NO_SHUFFLE")) {
            List<Double> global = jdbcTemplate.queryForList(
                    "SELECT s.expected_winrate FROM game_session s "
                            + "JOIN game_hand h ON h.id = s.hand_id "
                            + "WHERE h.game_mode = ? AND s.expected_winrate IS NOT NULL "
                            + "AND s.is_synthetic = 0 AND s.user_id > 0 AND s.started_at >= ? "
                            + "ORDER BY s.id DESC LIMIT " + GLOBAL_SAMPLE_CAP,
                    Double.class, mode, since);
            if (global.size() < MIN_SAMPLES * 2) {
                log.debug("模式 {} 全局样本不足（{}），跳过分布监控", mode, global.size());
                continue;
            }
            double[] baseline = new double[global.size()];
            for (int i = 0; i < global.size(); i++) {
                baseline[i] = global.get(i);
            }
            double[] sortedBaseline = KsStatistics.prepareSorted(baseline);
            if (sortedBaseline.length == 0) {
                continue;
            }

            // 单次查询汇总 7 天内全部活跃用户样本，消除 N+1 SQL 与基线重复排序
            java.util.Map<Long, List<Double>> samplesByUser = new java.util.LinkedHashMap<>();
            jdbcTemplate.query(
                    "SELECT s.user_id, s.expected_winrate FROM game_session s "
                            + "JOIN game_hand h ON h.id = s.hand_id "
                            + "WHERE h.game_mode = ? AND s.expected_winrate IS NOT NULL "
                            + "AND s.user_id > 0 AND s.started_at >= ?",
                    rs -> {
                        long uid = rs.getLong(1);
                        double winrate = rs.getDouble(2);
                        samplesByUser.computeIfAbsent(uid, k -> new ArrayList<>()).add(winrate);
                    },
                    mode, since);

            for (java.util.Map.Entry<Long, List<Double>> entry : samplesByUser.entrySet()) {
                List<Double> samples = entry.getValue();
                if (samples.size() < MIN_SAMPLES) {
                    continue;
                }
                double[] values = new double[samples.size()];
                for (int i = 0; i < samples.size(); i++) {
                    values[i] = samples.get(i);
                }
                double[] sortedValues = KsStatistics.prepareSorted(values);
                double d = KsStatistics.statisticSorted(sortedValues, sortedBaseline);
                double p = KsStatistics.pValue(d, sortedValues.length, sortedBaseline.length);
                if (p < ALERT_P) {
                    saveAlert(entry.getKey(), sortedValues.length, d, p, since);
                    alerts++;
                }
            }
        }
        return alerts;
    }

    private void saveAlert(long userId, int samples, double d, double p, Timestamp windowStart) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update(
                "INSERT INTO distribution_alert (id, user_id, sample_count, ks_statistic, p_value, "
                        + "window_start, window_end, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                idGenerator.nextId(), userId, samples, d, p, windowStart, now, now);
    }

    public List<java.util.Map<String, Object>> recentAlerts(int limit) {
        List<java.util.Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT a.id, a.user_id, u.nickname, a.sample_count, a.ks_statistic, a.p_value, a.created_at "
                        + "FROM distribution_alert a LEFT JOIN app_user u ON u.id = a.user_id "
                        + "ORDER BY a.created_at DESC LIMIT ?", Math.min(limit, 200));
        for (java.util.Map<String, Object> row : rows) {
            Object id = row.get("id");
            if (id != null) {
                row.put("id", String.valueOf(id));
            }
            Object userId = row.get("user_id");
            if (userId != null) {
                row.put("user_id", String.valueOf(userId));
            }
            Object samples = row.get("sample_count");
            int count = samples instanceof Number number ? number.intValue() : 0;
            row.put("preliminary", count < CONFIDENT_SAMPLES);
        }
        return rows;
    }

    public int baselineSampleCount() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM (SELECT 1 FROM game_session WHERE expected_winrate IS NOT NULL LIMIT "
                        + GLOBAL_SAMPLE_CAP + ") t", Integer.class);
        return count == null ? 0 : count;
    }

    public List<Double> baselineSamples() {
        List<Double> values = jdbcTemplate.queryForList(
                "SELECT expected_winrate FROM game_session WHERE expected_winrate IS NOT NULL "
                        + "ORDER BY id DESC LIMIT " + GLOBAL_SAMPLE_CAP, Double.class);
        return new ArrayList<>(values);
    }
}
