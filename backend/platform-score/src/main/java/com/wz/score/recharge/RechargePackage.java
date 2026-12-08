package com.wz.score.recharge;

/**
 * 充值档位。code 是需要同步配置到充值平台合作方档位映射的编码。
 */
public record RechargePackage(long id, String code, String name, int priceFen,
                              int coin, int bonusCoin, int sortNo) {

    public int totalCoin() {
        return coin + bonusCoin;
    }
}
