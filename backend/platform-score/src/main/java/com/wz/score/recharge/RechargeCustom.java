package com.wz.score.recharge;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;

import java.math.BigDecimal;

/**
 * 自定义充值金额校验。金额单位为分，要求整数元，1 元 = 100 蛙币。
 */
public final class RechargeCustom {

    public static final String PACKAGE_CODE = "custom";
    public static final String PACKAGE_NAME = "自定义充值";

    private RechargeCustom() {
    }

    public static int validate(RechargeProperties properties, Integer amountFen) {
        if (!properties.isCustomEnabled()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "自定义充值暂未开放");
        }
        if (amountFen == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请填写自定义金额");
        }
        if (amountFen < properties.getCustomMinFen() || amountFen > properties.getCustomMaxFen()) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "自定义金额需在 " + yuan(properties.getCustomMinFen()) + " 元到 "
                            + yuan(properties.getCustomMaxFen()) + " 元之间");
        }
        if (amountFen % 100 != 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "自定义金额需为整数元");
        }
        return amountFen;
    }

    private static String yuan(int fen) {
        return BigDecimal.valueOf(fen, 2).stripTrailingZeros().toPlainString();
    }
}
