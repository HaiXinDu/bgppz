package com.wz.common.bot;

import java.util.Collection;
import java.util.Optional;

/**
 * AI 模拟玩家身份提供接口（SPI）。
 * 由 platform-boot 的 AI 玩家池实现，供斗地主、麻将等多人牌桌模块按需拉取伪装真人身份，
 * 避免模块间循环依赖。
 */
public interface BotPersonaProvider {

    /**
     * 当前是否允许指定多人游戏的匹配桌用伪装 AI 玩家补位。
     */
    boolean isTableDisguiseEnabled(String gameCode);

    /**
     * 为指定游戏牌桌挑选一个未在当前牌桌中出现的 AI 玩家昵称与虚拟档案。
     */
    Optional<Persona> pickForTable(String gameCode, Collection<String> excludedNicknames);

    record Persona(long userId, String nickname, String style) {
    }
}
