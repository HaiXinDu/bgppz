package com.wz.blackjack;

import java.util.List;
import java.util.Optional;

public interface BlackjackRepository {

    void insert(BlackjackHandRecord record);

    void update(BlackjackHandRecord record);

    Optional<BlackjackHandRecord> findById(long id);

    Optional<BlackjackHandRecord> findActiveByUser(long userId);

    Optional<BlackjackHandRecord> findByUserAndReqId(long userId, String clientReqId);

    List<BlackjackHandRecord> recentByUser(long userId, int limit);
}
