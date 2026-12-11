package com.wz.common.rbac;

/**
 * 权限编码。与 rbac_permission.code 保持一致，避免注解里手写字符串。
 */
public final class RbacPermissions {

    public static final String POLICY_READ = "policy:read";
    public static final String POLICY_WRITE = "policy:write";
    public static final String HAND_READ = "hand:read";
    public static final String HAND_REPLAY = "hand:replay";
    public static final String ALERT_READ = "alert:read";
    public static final String ALERT_RUN = "alert:run";
    public static final String AUDIT_READ = "audit:read";
    public static final String STATS_READ = "stats:read";
    public static final String USER_READ = "user:read";
    public static final String USER_WRITE = "user:write";
    public static final String USER_RESET = "user:reset";
    public static final String USER_ROLE = "user:role";
    public static final String TABLE_READ = "table:read";
    public static final String TABLE_DISSOLVE = "table:dissolve";
    public static final String RECHARGE_READ = "recharge:read";
    public static final String RECHARGE_MANAGE = "recharge:manage";
    public static final String SYSTEM_INFO = "system:info";
    public static final String SYSTEM_CONFIG = "system:config";
    public static final String ROLE_MANAGE = "role:manage";

    private RbacPermissions() {
    }
}
