package com.wz.slot;

import java.util.List;
import java.util.Optional;

public interface SlotRepository {

    void save(SlotSpinRecord record);

    Optional<SlotSpinRecord> findByUserAndReqId(long userId, String clientReqId);

    List<SlotSpinRecord> recentByUser(long userId, int limit);
}
