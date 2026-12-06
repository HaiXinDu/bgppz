package com.wz.ddzz.hand;

public enum HandStatus {

    /** 叫地主阶段。 */
    BIDDING,
    /** 出牌阶段。 */
    PLAYING,
    /** 已结算。 */
    SETTLE,
    /** 三家都不叫，需要重新发牌。 */
    REDEAL
}
