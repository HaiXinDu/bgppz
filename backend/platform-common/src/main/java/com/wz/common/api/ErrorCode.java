package com.wz.common.api;

/**
 * 全局错误码。HTTP 状态码一律 200，业务结果由 code 表达，便于前端统一处理。
 */
public enum ErrorCode {

    OK(0, "ok"),
    BAD_REQUEST(40000, "请求参数错误"),
    UNAUTHORIZED(40100, "未登录或登录已过期"),
    FORBIDDEN(40300, "没有操作权限"),
    NOT_FOUND(40400, "资源不存在"),
    CONFLICT(40900, "资源已存在"),
    ILLEGAL_STATE(40910, "当前状态不允许该操作"),
    TOO_MANY_REQUESTS(42900, "请求过于频繁"),
    ILLEGAL_PLAY(42200, "出牌不合法"),
    NOT_YOUR_TURN(42201, "还没轮到你"),
    CARD_NOT_OWNED(42202, "手中没有这些牌"),
    SEAT_TAKEN(42203, "座位已被占用"),
    TABLE_FULL(42204, "牌桌已满"),
    INSUFFICIENT_COIN(42205, "蛙币不足"),
    POLICY_CONFLICT(42210, "发牌策略存在重叠"),
    GAME_DISABLED(42220, "该游戏暂未开放或已暂停"),
    BET_OUT_OF_RANGE(42221, "下注金额超出允许范围"),
    INTERNAL(50000, "服务器内部错误");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int code() {
        return code;
    }

    public String message() {
        return message;
    }
}
