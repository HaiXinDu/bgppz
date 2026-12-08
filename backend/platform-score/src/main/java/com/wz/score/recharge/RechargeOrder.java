package com.wz.score.recharge;

import java.time.LocalDateTime;

public record RechargeOrder(long id, String orderNo, long userId, String packageCode,
                            int amountFen, int coin, String status, String ticket,
                            String payUrl, String partnerOrderNo, String partnerEventId,
                            LocalDateTime createdAt, LocalDateTime paidAt) {
}
