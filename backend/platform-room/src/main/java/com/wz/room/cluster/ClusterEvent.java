package com.wz.room.cluster;

/**
 * 跨实例广播事件。userId 为 0 表示公开事件，否则是投递给单个玩家的私密消息。
 */
public record ClusterEvent(long tableId, long userId, String payloadJson) {
}
