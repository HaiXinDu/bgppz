package com.wz.score.recharge;

import java.time.LocalDateTime;

public record RechargeApplication(long id, String applyNo, long userId, String packageCode,
                                  String packageName, int amountFen, int coin, String status,
                                  String agreementVersion, LocalDateTime agreedAt, String remark,
                                  String reviewRemark, String reviewer, LocalDateTime reviewedAt,
                                  LocalDateTime createdAt, LocalDateTime updatedAt) {
}
