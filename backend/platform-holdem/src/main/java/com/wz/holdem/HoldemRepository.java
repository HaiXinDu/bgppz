package com.wz.holdem;

import java.util.List;
import java.util.Optional;

public interface HoldemRepository {

    void insert(HoldemHandRecord record);

    void update(HoldemHandRecord record);

    Optional<HoldemHandRecord> findById(long id);

    Optional<HoldemHandRecord> findActiveByUser(long userId);

    Optional<HoldemHandRecord> findByUserAndReqId(long userId, String clientReqId);

    List<HoldemHandRecord> recentByUser(long userId, int limit);
}
