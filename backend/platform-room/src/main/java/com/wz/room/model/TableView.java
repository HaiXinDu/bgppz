package com.wz.room.model;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.play.Play;

import java.util.ArrayList;
import java.util.List;

/**
 * 广播给全桌的视图。只包含公开信息，任何人的手牌都不会出现在这里；
 * 唯一的例外是结算后公开各家剩余手牌，方便复盘。
 */
public record TableView(long tableId, String roomCode, String status, int baseScore,
                        List<SeatView> seats, int currentSeat, int landlordSeat,
                        List<String> lastPlay, int lastPlayType, int lastPlaySeat, long deadline,
                        List<String> bottomCards, Integer multiplier, String handId, int winnerSeat,
                        int bombCount, String spring, List<Integer> deltas, List<ActionView> actions) {

    public static TableView of(Table table, long now) {
        HandRuntime hand = table.hand();
        boolean reveal = hand != null && hand.state().status() == com.wz.ddzz.hand.HandStatus.SETTLE;

        List<SeatView> seatViews = new ArrayList<>();
        for (Seat seat : table.seats()) {
            List<String> cards = reveal
                    ? hand.state().handOf(seat.no()).stream().map(Card::code).toList()
                    : List.of();
            seatViews.add(new SeatView(seat.no(), seat.nickname(), seat.occupied(),
                    seat.ready(), seat.online(), seat.robot(), seat.score(),
                    hand == null ? 0 : hand.state().handSizeOf(seat.no()), cards));
        }

        if (hand == null) {
            return new TableView(table.id(), table.roomCode(), table.status().name(),
                    table.baseScore(), seatViews, -1, -1, List.of(), 0, -1, 0,
                    List.of(), null, null, -1, 0, null, List.of(), List.of());
        }

        HandState state = hand.state();
        Play lastPlay = state.lastPlay();
        List<String> lastCards = lastPlay == null ? List.of()
                : lastPlay.cards().stream().map(Card::code).toList();
        int lastType = lastPlay == null ? 0 : lastPlay.type().ordinal();

        List<String> bottom = state.status() == com.wz.ddzz.hand.HandStatus.PLAYING
                || state.status() == com.wz.ddzz.hand.HandStatus.SETTLE
                ? state.bottomCards().stream().map(Card::code).toList()
                : List.of();

        Integer multiplier = state.settlement() == null ? null : state.settlement().multiplier();
        List<Integer> deltas = state.settlement() == null ? List.of() : state.settlement().deltas();
        List<ActionView> actions = hand.actions().stream()
                .map(action -> new ActionView(action.type(), action.seat(), action.score(), action.cards()))
                .toList();

        return new TableView(table.id(), table.roomCode(), state.status().name(), table.baseScore(),
                seatViews, state.currentSeat(), state.landlordSeat(), lastCards, lastType,
                state.lastPlaySeat(), hand.turnDeadline(), bottom, multiplier,
                String.valueOf(hand.handId()), state.winnerSeat(), state.bombCount(),
                state.springTag(), deltas, actions);
    }

    public record SeatView(int seat, String nickname, boolean occupied, boolean ready,
                           boolean online, boolean robot, int score, int handSize,
                           List<String> cards) {
    }

    /**
     * 本局动作流水（叫分、出牌、不出），用于前端还原记牌器、身份气泡与出牌轨迹。
     */
    public record ActionView(String type, int seat, int score, List<String> cards) {
    }
}
