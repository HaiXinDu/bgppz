package com.wz.ddzz.play;

/**
 * 出牌比较。火箭最大，炸弹次之，其余牌型必须同类型同长度才可比较。
 */
public final class PlayRules {

    private PlayRules() {
    }

    public static boolean canBeat(Play candidate, Play previous) {
        if (candidate == null || candidate.isPass()) {
            return false;
        }
        if (previous == null || previous.isPass()) {
            return true;
        }
        if (candidate.type() == PlayType.ROCKET) {
            return previous.type() != PlayType.ROCKET;
        }
        if (previous.type() == PlayType.ROCKET) {
            return false;
        }
        if (candidate.type() == PlayType.BOMB && previous.type() != PlayType.BOMB) {
            return true;
        }
        if (previous.type() == PlayType.BOMB && candidate.type() != PlayType.BOMB) {
            return false;
        }
        if (candidate.type() != previous.type()) {
            return false;
        }
        if (candidate.length() != previous.length()) {
            return false;
        }
        return candidate.mainRank() > previous.mainRank();
    }
}
