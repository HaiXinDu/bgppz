package com.wz.ddzz.hand;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayRules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 一局斗地主的状态机：叫分 → 出牌 → 结算。
 * 只负责规则与状态流转，不涉及网络、持久化和发牌，便于单测与复用。
 */
public final class HandState {

    public static final int SEAT_COUNT = 3;
    public static final int HAND_SIZE = 17;
    public static final int BOTTOM_SIZE = 3;
    public static final int MAX_BID = 3;

    private final List<List<Card>> hands;
    private final List<Card> bottomCards;
    private final int baseScore;

    private HandStatus status;
    private int currentSeat;
    private int landlordSeat = -1;
    private int highestBid;
    private int highestBidSeat = -1;
    private int bidsMade;

    private Play lastPlay;
    private int lastPlaySeat = -1;
    private int passCount;
    private final int[] playedRankCounts = new int[Card.RANK_BIG_JOKER + 1];
    private int bombCount;
    private int landlordPlayCount;
    private int farmerPlayCount;

    private Settlement settlement;
    private int maxPayout = Integer.MAX_VALUE;

    public void limitPayout(int limit) {
        if (limit <= 0) throw new IllegalArgumentException("赔付上限必须为正数");
        maxPayout = limit;
    }
    private int winnerSeat = -1;

    public HandState(List<List<Card>> hands, List<Card> bottomCards, int firstBidSeat, int baseScore) {
        if (hands == null || hands.size() != SEAT_COUNT) {
            throw new IllegalArgumentException("必须正好 3 个座位");
        }
        if (baseScore <= 0) {
            throw new IllegalArgumentException("底分必须大于 0");
        }

        Set<Card> seen = new HashSet<>();
        List<List<Card>> copies = new ArrayList<>(SEAT_COUNT);
        for (List<Card> hand : hands) {
            if (hand == null || hand.isEmpty()) {
                throw new IllegalArgumentException("手牌不能为空");
            }
            List<Card> copy = new ArrayList<>(hand);
            copy.sort(Comparator.naturalOrder());
            for (Card card : copy) {
                if (!seen.add(card)) {
                    throw new IllegalArgumentException("出现重复的牌: " + card.code());
                }
            }
            copies.add(copy);
        }

        List<Card> bottom = new ArrayList<>(bottomCards == null ? List.of() : bottomCards);
        for (Card card : bottom) {
            if (!seen.add(card)) {
                throw new IllegalArgumentException("出现重复的牌: " + card.code());
            }
        }

        this.hands = copies;
        this.bottomCards = bottom;
        this.baseScore = baseScore;
        this.status = HandStatus.BIDDING;
        this.currentSeat = Math.floorMod(firstBidSeat, SEAT_COUNT);
    }

    /**
     * 标准开局：17/17/17 + 底牌 3 张。
     */
    public static HandState standard(List<List<Card>> hands, List<Card> bottomCards, int firstBidSeat, int baseScore) {
        if (bottomCards == null || bottomCards.size() != BOTTOM_SIZE) {
            throw new IllegalArgumentException("底牌必须是 3 张");
        }
        for (List<Card> hand : hands) {
            if (hand == null || hand.size() != HAND_SIZE) {
                throw new IllegalArgumentException("每家手牌必须是 17 张");
            }
        }
        return new HandState(hands, bottomCards, firstBidSeat, baseScore);
    }

    public void bid(int seat, int score) {
        requireStatus(HandStatus.BIDDING);
        requireTurn(seat);
        if (score < 0 || score > MAX_BID) {
            throw new BizException(ErrorCode.BAD_REQUEST, "叫分只能是 0 到 3");
        }
        if (score > 0 && score <= highestBid) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "叫分必须高于当前最高分");
        }

        bidsMade++;
        if (score > 0) {
            highestBid = score;
            highestBidSeat = seat;
        }

        if (score == MAX_BID) {
            assignLandlord(seat);
            return;
        }
        if (bidsMade == SEAT_COUNT) {
            if (highestBidSeat < 0) {
                status = HandStatus.REDEAL;
                return;
            }
            assignLandlord(highestBidSeat);
            return;
        }
        currentSeat = nextSeat(currentSeat);
    }

    public void play(int seat, List<Card> cards) {
        requireStatus(HandStatus.PLAYING);
        requireTurn(seat);
        if (cards == null || cards.isEmpty()) {
            throw new BizException(ErrorCode.ILLEGAL_PLAY, "出牌不能为空");
        }

        Play play = PlayParser.parse(cards);
        if (!PlayRules.canBeat(play, lastPlay)) {
            throw new BizException(ErrorCode.ILLEGAL_PLAY, "压不过上家的牌");
        }
        removeCards(seat, cards);
        for (Card card : play.cards()) {
            playedRankCounts[card.rank()]++;
        }

        if (play.bomb()) {
            bombCount++;
        }
        if (seat == landlordSeat) {
            landlordPlayCount++;
        } else {
            farmerPlayCount++;
        }

        lastPlay = play;
        lastPlaySeat = seat;
        passCount = 0;

        if (hands.get(seat).isEmpty()) {
            settle(seat);
            return;
        }
        currentSeat = nextSeat(seat);
    }

    public void pass(int seat) {
        requireStatus(HandStatus.PLAYING);
        requireTurn(seat);
        if (lastPlay == null) {
            throw new BizException(ErrorCode.ILLEGAL_PLAY, "本轮先手必须出牌");
        }

        passCount++;
        if (passCount >= SEAT_COUNT - 1) {
            lastPlay = null;
            passCount = 0;
            currentSeat = lastPlaySeat;
            return;
        }
        currentSeat = nextSeat(seat);
    }

    private void assignLandlord(int seat) {
        landlordSeat = seat;
        hands.get(seat).addAll(bottomCards);
        hands.get(seat).sort(Comparator.naturalOrder());
        status = HandStatus.PLAYING;
        currentSeat = seat;
        lastPlay = null;
        lastPlaySeat = -1;
        passCount = 0;
    }

    private void settle(int winner) {
        winnerSeat = winner;
        boolean landlordWin = winner == landlordSeat;
        int bidFactor = Math.max(1, highestBid);
        int multiplier = bidFactor * (1 << bombCount);
        if (landlordWin && farmerPlayCount == 0) {
            multiplier *= 2;
        }
        if (!landlordWin && landlordPlayCount == 1) {
            multiplier *= 2;
        }

        // Cap total winnings and preserve the zero-sum split between landlord and farmers.
        int unit = (int) Math.min((long) baseScore * multiplier, maxPayout / 2L);
        List<Integer> deltas = new ArrayList<>(SEAT_COUNT);
        for (int seat = 0; seat < SEAT_COUNT; seat++) {
            if (seat == landlordSeat) {
                deltas.add(landlordWin ? unit * 2 : -unit * 2);
            } else {
                deltas.add(landlordWin ? -unit : unit);
            }
        }

        settlement = new Settlement(landlordSeat, landlordWin, multiplier, deltas);
        status = HandStatus.SETTLE;
    }

    private void removeCards(int seat, List<Card> cards) {
        List<Card> hand = new ArrayList<>(hands.get(seat));
        for (Card card : cards) {
            if (!hand.remove(card)) {
                throw new BizException(ErrorCode.CARD_NOT_OWNED, "手中没有这张牌: " + card.code());
            }
        }
        hand.sort(Comparator.naturalOrder());
        hands.set(seat, hand);
    }

    private void requireStatus(HandStatus expected) {
        if (status != expected) {
            throw new BizException(ErrorCode.ILLEGAL_STATE,
                    "当前状态是 " + status + "，不能执行该操作");
        }
    }

    private void requireTurn(int seat) {
        if (seat != currentSeat) {
            throw new BizException(ErrorCode.NOT_YOUR_TURN);
        }
    }

    private static int nextSeat(int seat) {
        return (seat + 1) % SEAT_COUNT;
    }

    public HandStatus status() {
        return status;
    }

    public int currentSeat() {
        return currentSeat;
    }

    public int landlordSeat() {
        return landlordSeat;
    }

    public int highestBid() {
        return highestBid;
    }

    public int bidsMade() {
        return bidsMade;
    }

    public int bombCount() {
        return bombCount;
    }

    /**
     * 结算后返回春天标记：地主获胜且农民一手未出为“春天”，
     * 农民获胜且地主只出过一手为“反春天”。
     */
    public String springTag() {
        if (settlement == null) {
            return null;
        }
        if (settlement.landlordWin() && farmerPlayCount == 0) {
            return "春天";
        }
        if (!settlement.landlordWin() && landlordPlayCount == 1) {
            return "反春天";
        }
        return null;
    }

    public Play lastPlay() {
        return lastPlay;
    }

    public int lastPlaySeat() {
        return lastPlaySeat;
    }

    public Settlement settlement() {
        return settlement;
    }

    public int winnerSeat() {
        return winnerSeat;
    }

    public List<Card> handOf(int seat) {
        return List.copyOf(hands.get(seat));
    }

    public int handSizeOf(int seat) {
        return hands.get(seat).size();
    }

    /** 只统计已成功打出的公开牌。快照重放也走 play，不需要另外存档。 */
    public int[] playedRankCounts() {
        return playedRankCounts.clone();
    }

    /**
     * 底牌在叫地主结束前不可见，防止提前泄露。
     */
    public List<Card> bottomCards() {
        if (status == HandStatus.BIDDING || status == HandStatus.REDEAL) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "叫地主结束前不能查看底牌");
        }
        return List.copyOf(bottomCards);
    }
}
