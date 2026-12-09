package com.wz.lottery;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface LotteryRepository {

    Optional<LotteryIssue> findCurrentOpen();

    Optional<LotteryIssue> findByIssueNo(String issueNo);

    Optional<String> findLatestIssueNoByPrefix(String prefix);

    List<LotteryIssue> findDueForDraw(LocalDateTime now);

    List<LotteryIssue> findStaleDrawing(LocalDateTime updatedBefore);

    List<LotteryIssue> recentSettled(int limit);

    List<LotteryIssue> recentAll(int limit);

    void insertIssue(LotteryIssue issue);

    boolean tryClaimDrawing(long issueId, LocalDateTime now);

    void incrementIssueTotals(long issueId, int betAmount, LocalDateTime now);

    void markIssueSettled(long issueId, String redBalls, int blueBall,
                          int ticketCount, int totalBet, int totalPayout,
                          int winnerCount, LocalDateTime settledAt);

    void insertTicket(LotteryTicket ticket);

    Optional<LotteryTicket> findTicketByUserAndReqId(long userId, String clientReqId);

    List<LotteryTicket> findAllTicketsByIssue(long issueId);

    List<LotteryTicket> findPendingTicketsByIssue(long issueId);

    boolean settleTicket(long ticketId, String status, int prizeLevel,
                         int redHits, boolean blueHit, int payoutAmount, LocalDateTime settledAt);

    List<LotteryTicket> recentTicketsByUser(long userId, int limit);
}
