-- 清理集成测试写入的充值档位与测试数据，避免出现在玩家充值页。
-- 这些 code / user_id / app_id 仅用于本地集成测试，不属于正式数据。
DELETE FROM coin_ledger WHERE user_id IN (8201, 8301, 8401, 8402);
DELETE FROM recharge_application
WHERE user_id IN (8201, 8301, 8401, 8402)
   OR package_code IN ('wz_test_6', 'wz_manual_test', 'wz_manual_api_test', 'wz_open_test', 'wz_open_other');
DELETE FROM recharge_order WHERE user_id IN (8201, 8301, 8401, 8402);
DELETE FROM open_recharge_order WHERE user_id IN (8401, 8402) OR app_id = 'test-partner';
DELETE FROM open_user_binding WHERE user_id IN (8401, 8402) OR app_id = 'test-partner';
DELETE FROM control_audit WHERE user_id IN (8201, 8301, 8401, 8402) AND action LIKE 'RECHARGE_%';
DELETE FROM app_user WHERE id IN (8201, 8301, 8401, 8402);
DELETE FROM recharge_package
WHERE code IN ('wz_test_6', 'wz_manual_test', 'wz_manual_api_test', 'wz_open_test', 'wz_open_other');
