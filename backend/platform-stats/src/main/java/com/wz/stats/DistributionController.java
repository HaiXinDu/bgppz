package com.wz.stats;

import com.wz.common.api.ApiResult;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class DistributionController {

    private final DistributionMonitor monitor;

    public DistributionController(DistributionMonitor monitor) {
        this.monitor = monitor;
    }

    @GetMapping("/alerts")
    @RequirePermission(RbacPermissions.ALERT_READ)
    public ApiResult<List<Map<String, Object>>> alerts(@RequestParam(defaultValue = "20") int limit) {
        return ApiResult.ok(monitor.recentAlerts(limit));
    }

    @PostMapping("/monitor/run")
    @RequirePermission(RbacPermissions.ALERT_RUN)
    public ApiResult<Map<String, Object>> run() {
        int alerts = monitor.run();
        return ApiResult.ok(Map.of("newAlerts", alerts,
                "baselineSamples", monitor.baselineSamples().size()));
    }
}
