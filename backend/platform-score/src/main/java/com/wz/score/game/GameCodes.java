package com.wz.score.game;

/**
 * 平台全部游戏的唯一编码来源。
 *
 * <p>游戏模块（slot/lottery/roulette/mahjong/blackjack/baccarat/holdem）与内核
 * （钱包流水、游戏目录、后台统计）统一引用这里的常量，不再各自定义字符串字面量。
 * 编码与 {@code game_catalog.game_code}、{@code coin_ledger.game_code} 保持一致。</p>
 */
public final class GameCodes {

    /** 斗地主（实时牌桌，由 platform-room 承载）。 */
    public static final String DDZZ = "ddzz";
    public static final String SLOT = "slot";
    public static final String LOTTERY = "lottery";
    public static final String ROULETTE = "roulette";
    public static final String MAHJONG = "mahjong";
    public static final String BLACKJACK = "blackjack";
    public static final String BACCARAT = "baccarat";
    public static final String HOLDEM = "holdem";

    /** 非游戏来源的流水（充值、后台发放等）。 */
    public static final String PLATFORM = "platform";

    private GameCodes() {
    }
}
