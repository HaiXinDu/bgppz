package com.wz.room.service;

/**
 * 牌桌广播出口。公开事件走主题，私密手牌按用户投递。
 */
public interface TableBroadcaster {

    void broadcast(long tableId, Object payload);

    void sendToUser(long tableId, long userId, Object payload);

    static TableBroadcaster noop() {
        return new TableBroadcaster() {
            @Override
            public void broadcast(long tableId, Object payload) {
            }

            @Override
            public void sendToUser(long tableId, long userId, Object payload) {
            }
        };
    }
}
