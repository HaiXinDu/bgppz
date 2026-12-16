package com.wz.room.repo;

import com.wz.deal.DealResult;
import com.wz.ddzz.play.Play;

/**
 * 对局持久化出口。默认实现直接落 MySQL，测试可用 Noop。
 * 所有方法都不应该抛出影响主流程的异常。
 */
public interface GameRepository {

    long saveHand(long tableId, int roundNo, int baseScore, DealResult deal, Long policyId, long[] userIds);

    default long saveHand(long tableId, int roundNo, int baseScore, DealResult deal,
                          Long policyId, int targetSeat, long[] userIds) {
        return saveHand(tableId, roundNo, baseScore, deal, policyId, userIds);
    }

    void saveBid(long handId, int seq, int seat, int score, String source);

    void savePlay(long handId, int seq, int seat, Play play, String source);

    void settleHand(long handId, int landlordSeat, int winnerSeat, int multiplier, int[] deltas);

    default void markHandStatus(long handId, String status) {
    }

    static GameRepository noop() {
        return new GameRepository() {
            @Override
            public long saveHand(long tableId, int roundNo, int baseScore, DealResult deal,
                                 Long policyId, long[] userIds) {
                return 0;
            }

            @Override
            public void saveBid(long handId, int seq, int seat, int score, String source) {
            }

            @Override
            public void savePlay(long handId, int seq, int seat, Play play, String source) {
            }

            @Override
            public void settleHand(long handId, int landlordSeat, int winnerSeat, int multiplier, int[] deltas) {
            }
        };
    }
}
