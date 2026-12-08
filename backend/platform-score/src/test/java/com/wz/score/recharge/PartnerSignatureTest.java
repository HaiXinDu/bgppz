package com.wz.score.recharge;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PartnerSignatureTest {

    @Test
    @DisplayName("签名与接口文档示例一致，并支持验签")
    void matchesDocumentedAlgorithm() {
        String secret = "demo_game_001_secret_2026";
        String body = "{\"partnerOrderNo\":\"G1\"}";
        String signature = PartnerSignature.sign(secret, "POST", "/api/partner/orders",
                "1796697570965", "8f3c", body);

        assertThat(signature).isEqualTo(
                "0a5d968d042dfbf26fde28e005e04a03d94e5a9f669839c77c8678c7c0079ecf");
        assertThat(PartnerSignature.verify(secret, "POST", "/api/partner/orders",
                "1796697570965", "8f3c", body, signature)).isTrue();
        assertThat(PartnerSignature.verify(secret, "POST", "/api/partner/orders",
                "1796697570965", "8f3c", body, "bad-signature")).isFalse();
    }
}
