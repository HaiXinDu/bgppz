package com.wz.holdem;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface HoldemRepository {

    void insert(HoldemHandRecord record);

    void update(HoldemHandRecord record);

    Optional<HoldemHandRecord> findById(long id);

    Optional<HoldemHandRecord> findActiveByUser(long userId);

    Optional<HoldemHandRecord> findByUserAndReqId(long userId, String clientReqId);

    Optional<HoldemHandRecord> findLatestSettled(long userId);

    int countCreatedSince(long userId, LocalDateTime since);

    List<HoldemHandRecord> recentByUser(long userId, int limit);
}
