-- 充值审核属于日常运营操作，允许授予 ADMIN；与 user:write 的敏感级别保持一致
UPDATE rbac_permission
SET sensitive_flag = 0
WHERE code = 'recharge:manage';
