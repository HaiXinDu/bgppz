package com.wz.baccarat;

import java.util.List;
import java.util.Optional;

public interface BaccaratRepository {

    void insert(BaccaratRoundRecord record);

    Optional<BaccaratRoundRecord> findByUserAndReqId(long userId, String clientReqId);

    List<BaccaratRoundRecord> recentByUser(long userId, int limit);
}
