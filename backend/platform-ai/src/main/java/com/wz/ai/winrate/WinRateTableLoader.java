package com.wz.ai.winrate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 从 classpath 加载标定表。文件缺失时退化成启发式估计，不阻塞启动。
 */
public final class WinRateTableLoader {

    private static final Logger log = LoggerFactory.getLogger(WinRateTableLoader.class);
    private static final String RESOURCE = "/winrate-table.csv";

    private WinRateTableLoader() {
    }

    public static WinRateTable fromClasspath() {
        try (InputStream stream = WinRateTableLoader.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                log.warn("未找到 {}，手牌胜率退化为启发式估计", RESOURCE);
                return WinRateTable.empty();
            }
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                }
            }
            WinRateTable table = WinRateTable.fromLines(lines).freeze();
            log.info("胜率标定表已加载：{} 个桶，{} 条样本", table.bucketCount(), table.sampleCount());
            return table;
        } catch (Exception e) {
            log.warn("加载胜率标定表失败，退化为启发式估计: {}", e.getMessage());
            return WinRateTable.empty();
        }
    }
}
