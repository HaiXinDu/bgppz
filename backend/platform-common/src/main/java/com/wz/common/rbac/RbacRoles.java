package com.wz.common.rbac;

/**
 * 内置角色编码。自定义角色由后台创建，编码不允许与这些值冲突。
 */
public final class RbacRoles {

    public static final String SUPER_ADMIN = "SUPER_ADMIN";
    public static final String ADMIN = "ADMIN";
    public static final String OPERATOR = "OPERATOR";
    public static final String AUDITOR = "AUDITOR";
    public static final String SUPPORT = "SUPPORT";
    public static final String PLAYER = "PLAYER";

    private RbacRoles() {
    }
}
