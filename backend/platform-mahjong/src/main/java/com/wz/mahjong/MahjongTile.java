package com.wz.mahjong;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;

import java.util.Locale;

/**
 * 推倒胡 108 张麻将牌工具（万 W1-W9、条 T1-T9、筒 B1-B9）。
 */
public final class MahjongTile {

    public static final int TYPE_COUNT = 27;
    public static final int DECK_SIZE = 108;

    private static final String[] SUIT_PREFIX = {"W", "T", "B"};
    private static final String[] SUIT_NAME = {"万", "条", "筒"};
    private static final String[] NUM_CN = {"一", "二", "三", "四", "五", "六", "七", "八", "九"};

    private MahjongTile() {
    }

    public static int suitOf(int tileId) {
        return tileId / 9;
    }

    public static int rankOf(int tileId) {
        return (tileId % 9) + 1;
    }

    public static String toCode(int tileId) {
        if (tileId < 0 || tileId >= TYPE_COUNT) {
            throw new IllegalArgumentException("Invalid tileId: " + tileId);
        }
        return SUIT_PREFIX[suitOf(tileId)] + rankOf(tileId);
    }

    public static String labelOf(int tileId) {
        if (tileId < 0 || tileId >= TYPE_COUNT) {
            return "?";
        }
        return NUM_CN[tileId % 9] + SUIT_NAME[suitOf(tileId)];
    }

    public static int fromCode(String code) {
        if (code == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "牌面编码不能为空");
        }
        String trimmed = code.trim().toUpperCase(Locale.ROOT);
        if (trimmed.length() != 2) {
            throw new BizException(ErrorCode.BAD_REQUEST, "无效麻将牌: " + code);
        }
        int suit = switch (trimmed.charAt(0)) {
            case 'W' -> 0;
            case 'T' -> 1;
            case 'B' -> 2;
            default -> throw new BizException(ErrorCode.BAD_REQUEST, "无效麻将花色: " + code);
        };
        char rankChar = trimmed.charAt(1);
        if (rankChar < '1' || rankChar > '9') {
            throw new BizException(ErrorCode.BAD_REQUEST, "无效麻将点数: " + code);
        }
        return suit * 9 + (rankChar - '1');
    }
}
