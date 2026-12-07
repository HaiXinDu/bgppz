package com.wz.room.model;

import com.wz.deal.DealResult;
import com.wz.ddzz.hand.HandState;
import com.wz.room.snapshot.TableSnapshot;

import java.util.ArrayList;
import java.util.List;

/**
 * 一局牌的运行态。state 负责规则，deal 负责发牌与可复现，
 * actions 记录决策流水用于重启后重放。
 */
public final class HandRuntime {

    private final long handId;
    private final HandState state;
    private final DealResult deal;
    private final List<TableSnapshot.ActionRecord> actions = new ArrayList<>();
    private volatile long turnDeadline;
    private int playSeq;

    public HandRuntime(long handId, HandState state, DealResult deal, long turnDeadline) {
        this.handId = handId;
        this.state = state;
        this.deal = deal;
        this.turnDeadline = turnDeadline;
    }

    public long handId() {
        return handId;
    }

    public HandState state() {
        return state;
    }

    public DealResult deal() {
        return deal;
    }

    public long turnDeadline() {
        return turnDeadline;
    }

    public void resetDeadline(long deadline) {
        this.turnDeadline = deadline;
    }

    public int nextPlaySeq() {
        return ++playSeq;
    }

    public void record(TableSnapshot.ActionRecord action) {
        actions.add(action);
    }

    public List<TableSnapshot.ActionRecord> actions() {
        return List.copyOf(actions);
    }

    public void restoreSeq(int seq) {
        this.playSeq = seq;
    }
}
