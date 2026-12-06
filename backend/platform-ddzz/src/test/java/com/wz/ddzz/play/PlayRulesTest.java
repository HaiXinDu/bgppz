package com.wz.ddzz.play;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlayRulesTest {

    @Test
    @DisplayName("同类型同长度比点数")
    void sameTypeCompare() {
        assertThat(PlayRules.canBeat(PlayParser.parse("S4"), PlayParser.parse("S3"))).isTrue();
        assertThat(PlayRules.canBeat(PlayParser.parse("S3"), PlayParser.parse("S4"))).isFalse();
        assertThat(PlayRules.canBeat(
                PlayParser.parse("S4", "H4"),
                PlayParser.parse("S3", "H3"))).isTrue();
    }

    @Test
    @DisplayName("不同类型不可比较")
    void differentType() {
        assertThat(PlayRules.canBeat(
                PlayParser.parse("S4", "H4"),
                PlayParser.parse("S3"))).isFalse();
        assertThat(PlayRules.canBeat(
                PlayParser.parse("S3", "H4", "C5", "D6", "S7", "H8"),
                PlayParser.parse("S3", "H4", "C5", "D6", "S7"))).isFalse();
    }

    @Test
    @DisplayName("炸弹压普通牌型，火箭压一切")
    void bombs() {
        Play bomb = PlayParser.parse("S9", "H9", "C9", "D9");
        Play rocket = PlayParser.parse("JB", "JR");
        Play straight = PlayParser.parse("S3", "H4", "C5", "D6", "S7");

        assertThat(PlayRules.canBeat(bomb, straight)).isTrue();
        assertThat(PlayRules.canBeat(straight, bomb)).isFalse();
        assertThat(PlayRules.canBeat(rocket, bomb)).isTrue();
        assertThat(PlayRules.canBeat(bomb, rocket)).isFalse();
    }

    @Test
    @DisplayName("炸弹之间比点数")
    void bombAgainstBomb() {
        Play small = PlayParser.parse("S5", "H5", "C5", "D5");
        Play big = PlayParser.parse("S6", "H6", "C6", "D6");
        assertThat(PlayRules.canBeat(big, small)).isTrue();
        assertThat(PlayRules.canBeat(small, big)).isFalse();
    }

    @Test
    @DisplayName("过牌不能压任何牌，任何牌都能压过牌之后先手")
    void passHandling() {
        Play pass = Play.pass();
        assertThat(PlayRules.canBeat(pass, PlayParser.parse("S3"))).isFalse();
        assertThat(PlayRules.canBeat(PlayParser.parse("S3"), pass)).isTrue();
        assertThat(PlayRules.canBeat(PlayParser.parse("S3"), null)).isTrue();
    }
}
