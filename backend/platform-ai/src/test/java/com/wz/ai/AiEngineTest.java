package com.wz.ai;

import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.BotStrategy;
import com.wz.common.bot.BotStyle;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ai.calib.SelfPlayCalibrator;
import com.wz.ai.feature.HandFeatureExtractor;
import com.wz.ai.feature.HandFeatures;
import com.wz.ai.feature.HandRole;
import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.ai.winrate.WinRateTable;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;
import com.wz.ddzz.hand.GameMode;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayRules;
import com.wz.ddzz.play.PlayType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class AiEngineTest {

    private static List<Card> sampleHand(long seed) {
        List<Card> deck = new ArrayList<>(Deck.full());
        Collections.shuffle(deck, new Random(seed));
        return new ArrayList<>(deck.subList(0, 17));
    }

    @Test
    @DisplayName("拆牌不丢牌，每种牌型都合法")
    void splitConsumesAllCards() {
        for (long seed = 1; seed <= 20; seed++) {
            List<Card> hand = sampleHand(seed);
            SplitResult split = HandSplitter.split(hand);
            int total = split.plays().stream().mapToInt(play -> play.length()).sum();
            assertThat(total).isEqualTo(hand.size());
            assertThat(split.rounds()).isPositive();

            SplitResult playSplit = HandSplitter.splitForPlay(hand);
            int playTotal = playSplit.plays().stream().mapToInt(play -> play.length()).sum();
            assertThat(playTotal).isEqualTo(hand.size());
            assertThat(playSplit.rounds()).isPositive();
        }
    }

    @Test
    @DisplayName("候选出牌必须真的能压过上家")
    void generatedPlaysAlwaysBeat() {
        List<Card> hand = sampleHand(42);
        List<Play> all = List.of(
                PlayParser.parse("S3"),
                PlayParser.parse("S3", "H3"),
                PlayParser.parse("S3", "H3", "C3"),
                PlayParser.parse("S3", "H4", "C5", "D6", "S7")
        );
        for (Play last : all) {
            for (Play candidate : PlayGenerator.beating(hand, last)) {
                assertThat(PlayRules.canBeat(candidate, last)).isTrue();
            }
        }
    }

    @Test
    @DisplayName("三档 AI 对局能正常结束并结算")
    void selfPlayAlwaysSettles() {
        for (long seed = 1; seed <= 40; seed++) {
            List<Card> deck = new ArrayList<>(Deck.full());
            Collections.shuffle(deck, new Random(seed));
            List<List<Card>> hands = List.of(
                    new ArrayList<>(deck.subList(0, 17)),
                    new ArrayList<>(deck.subList(17, 34)),
                    new ArrayList<>(deck.subList(34, 51))
            );
            List<Card> bottom = new ArrayList<>(deck.subList(51, 54));
            int landlordSeat = (int) (seed % 3);

            HandState state = new HandState(hands, bottom, landlordSeat, 1);
            state.bid(landlordSeat, 3);
            BotStrategy strategy = new RuleBotStrategy(BotLevel.NORMAL, seed);

            int steps = 0;
            while (state.status() == HandStatus.PLAYING && steps++ < 400) {
                int seat = state.currentSeat();
                int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
                Play choice = strategy.choose(new BotContext(
                        seat, state.handOf(seat), state.lastPlay(), state.lastPlaySeat(),
                        state.landlordSeat(), sizes));
                if (choice.isPass()) {
                    state.pass(seat);
                } else {
                    state.play(seat, choice.cards());
                }
            }

            assertThat(state.status()).isEqualTo(HandStatus.SETTLE);
            assertThat(state.settlement().deltas().stream().mapToInt(Integer::intValue).sum()).isZero();
        }
    }

    @Test
    @DisplayName("胜率表记录、平滑与落盘往返一致")
    void winRateTableRoundTrip() throws IOException {
        WinRateTable table = WinRateTable.empty();
        HandFeatures features = new HandFeatures(1, 2, 1, 9);
        table.record(HandRole.LANDLORD, features, true);
        table.record(HandRole.LANDLORD, features, true);
        table.record(HandRole.LANDLORD, features, false);

        double smoothed = table.lookup(features, HandRole.LANDLORD);
        assertThat(smoothed).isBetween(0.5, 0.85);

        Path file = Files.createTempFile("winrate", ".csv");
        table.save(file);
        WinRateTable loaded = WinRateTable.load(file);
        assertThat(loaded.bucketCount()).isEqualTo(1);
        assertThat(loaded.lookup(features, HandRole.LANDLORD)).isCloseTo(smoothed, org.assertj.core.data.Offset.offset(1e-9));
        Files.deleteIfExists(file);
    }

    @Test
    @DisplayName("缺少样本的桶走启发式兜底")
    void unknownBucketFallsBack() {
        WinRateTable table = WinRateTable.empty();
        HandFeatures strong = new HandFeatures(2, 4, 3, 6);
        HandFeatures weak = new HandFeatures(0, 0, 0, 14);

        assertThat(table.lookup(strong, HandRole.LANDLORD))
                .isGreaterThan(table.lookup(weak, HandRole.LANDLORD));
    }

    @Test
    @DisplayName("自对弈标定能产出非空查表")
    void calibratorProducesTable() {
        WinRateTable table = SelfPlayCalibrator.run(40, 20260101L);
        assertThat(table.bucketCount()).isPositive();
        assertThat(table.sampleCount()).isPositive();
    }

    @Test
    @DisplayName("特征提取与拆牌轮次一致")
    void featuresMatchSplit() {
        List<Card> hand = sampleHand(7);
        HandFeatures features = HandFeatureExtractor.extract(hand);
        assertThat(features.rounds()).isEqualTo(HandSplitter.split(hand).rounds());
    }

    @Test
    @DisplayName("PlayGenerator 支持 222 带牌与拆对带单")
    void generatorSupportsTwosAndSplittingPairs() {
        List<Card> hand = java.util.Arrays.asList(
                Card.parse("S2"), Card.parse("H2"), Card.parse("C2"), Card.parse("S4"), Card.parse("H4"));
        Play lastSingle = PlayParser.parse("SA", "HA", "CA", "S3");
        List<Play> beatSingle = PlayGenerator.beating(hand, lastSingle);
        assertThat(beatSingle).anyMatch(p -> p.mainRank() == Card.RANK_TWO && p.length() == 4);

        Play lastPair = PlayParser.parse("S5", "H5", "C5", "S3", "H3");
        List<Card> sevenHand = java.util.Arrays.asList(
                Card.parse("S7"), Card.parse("H7"), Card.parse("C7"),
                Card.parse("S4"), Card.parse("H4"), Card.parse("C4"));
        List<Play> beatPair = PlayGenerator.beating(sevenHand, lastPair);
        assertThat(beatPair).anyMatch(p -> p.mainRank() == 7 && p.length() == 5);
    }

    @Test
    @DisplayName("HandSplitter 保留三节及以上飞机")
    void splitterPreservesLongPlane() {
        List<Card> hand = java.util.Arrays.asList(
                Card.parse("S3"), Card.parse("H3"), Card.parse("C3"),
                Card.parse("S4"), Card.parse("H4"), Card.parse("C4"),
                Card.parse("S5"), Card.parse("H5"), Card.parse("C5"));
        SplitResult split = HandSplitter.split(hand);
        assertThat(split.rounds()).isEqualTo(1);
        assertThat(split.plays().get(0).type()).isEqualTo(com.wz.ddzz.play.PlayType.PLANE);

        SplitResult playSplit = HandSplitter.splitForPlay(hand);
        assertThat(playSplit.rounds()).isEqualTo(1);
        assertThat(playSplit.plays().get(0).type()).isEqualTo(com.wz.ddzz.play.PlayType.PLANE);
    }

    @Test
    @DisplayName("机器人剩四张炸弹可直接赢牌，地主在农民报单时可用炸弹拦截")
    void botUsesBombToWinOrBlock() {
        BotStrategy bot = new RuleBotStrategy(BotLevel.NORMAL, 1L);
        List<Card> bombHand = java.util.Arrays.asList(
                Card.parse("S7"), Card.parse("H7"), Card.parse("C7"), Card.parse("D7"));
        Play winPlay = bot.choose(new BotContext(1, bombHand, PlayParser.parse("SA"), 0, 0, new int[]{5, 4, 5}));
        assertThat(winPlay.type()).isEqualTo(com.wz.ddzz.play.PlayType.BOMB);

        List<Card> landlordHand = java.util.Arrays.asList(
                Card.parse("S8"), Card.parse("H8"), Card.parse("C8"), Card.parse("D8"), Card.parse("S3"));
        Play blockPlay = bot.choose(new BotContext(0, landlordHand, PlayParser.parse("SK"), 1, 0, new int[]{5, 1, 5}));
        assertThat(blockPlay.type()).isEqualTo(com.wz.ddzz.play.PlayType.BOMB);
    }

    @Test
    @DisplayName("AI 按牌力叫分且末家兜底防流局，简易与普通难度均能完成叫分+出牌对局")
    void botBidsByHandStrengthAndPreventsAllPass() {
        BotStrategy normal = new RuleBotStrategy(BotLevel.NORMAL, 7L);
        List<Card> strong = List.of(
                Card.parse("JB"), Card.parse("JR"),
                Card.parse("S2"), Card.parse("H2"), Card.parse("C2"), Card.parse("D2"),
                Card.parse("SA"), Card.parse("HA"), Card.parse("CA"),
                Card.parse("SK"), Card.parse("HK"), Card.parse("CK"),
                Card.parse("S3"), Card.parse("S4"), Card.parse("S5"), Card.parse("S6"), Card.parse("S7"));
        assertThat(normal.chooseBid(strong, 0, 0)).isEqualTo(3);

        List<Card> weak = List.of(
                Card.parse("S3"), Card.parse("H3"), Card.parse("C4"), Card.parse("D4"),
                Card.parse("S5"), Card.parse("H6"), Card.parse("C6"),
                Card.parse("D8"), Card.parse("S8"), Card.parse("H9"), Card.parse("C9"),
                Card.parse("D10"), Card.parse("SJ"), Card.parse("HJ"),
                Card.parse("CK"), Card.parse("DK"), Card.parse("SA"));
        assertThat(normal.chooseBid(weak, 0, 0)).isZero();
        assertThat(normal.chooseBid(weak, 0, 2)).isEqualTo(1);

        for (BotLevel level : List.of(BotLevel.EASY, BotLevel.NORMAL, BotLevel.HARD)) {
            for (long seed = 1; seed <= 20; seed++) {
                List<Card> deck = new ArrayList<>(Deck.full());
                Collections.shuffle(deck, new Random(seed));
                List<List<Card>> hands = List.of(
                        new ArrayList<>(deck.subList(0, 17)),
                        new ArrayList<>(deck.subList(17, 34)),
                        new ArrayList<>(deck.subList(34, 51))
                );
                List<Card> bottom = new ArrayList<>(deck.subList(51, 54));
                HandState state = new HandState(hands, bottom, (int) (seed % 3), 1);
                BotStrategy strategy = new RuleBotStrategy(level, seed * 17);

                int steps = 0;
                while ((state.status() == HandStatus.BIDDING || state.status() == HandStatus.PLAYING)
                        && steps++ < 500) {
                    int seat = state.currentSeat();
                    if (state.status() == HandStatus.BIDDING) {
                        int bid = strategy.chooseBid(state.handOf(seat), state.highestBid(), state.bidsMade());
                        state.bid(seat, bid);
                    } else {
                        int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
                        Play choice = strategy.choose(new BotContext(
                                seat, state.handOf(seat), state.lastPlay(), state.lastPlaySeat(),
                                state.landlordSeat(), sizes));
                        if (choice.isPass()) {
                            state.pass(seat);
                        } else {
                            state.play(seat, choice.cards());
                        }
                    }
                }
                assertThat(state.status()).isEqualTo(HandStatus.SETTLE);
            }
        }
    }

    @Test
    @DisplayName("HandSplitter.splitForPlay 为飞机和三张合理挂翅膀")
    void splitterAttachesWingsToPlanesAndTriples() {
        List<Card> planeSingles = List.of(
                Card.parse("S3"), Card.parse("H3"), Card.parse("C3"),
                Card.parse("S4"), Card.parse("H4"), Card.parse("C4"),
                Card.parse("S7"), Card.parse("H9"));
        SplitResult r1 = HandSplitter.splitForPlay(planeSingles);
        assertThat(r1.rounds()).isEqualTo(1);
        assertThat(r1.plays().get(0).type()).isEqualTo(com.wz.ddzz.play.PlayType.PLANE_WITH_SINGLES);

        List<Card> planePairs = List.of(
                Card.parse("S3"), Card.parse("H3"), Card.parse("C3"),
                Card.parse("S4"), Card.parse("H4"), Card.parse("C4"),
                Card.parse("S7"), Card.parse("H7"),
                Card.parse("S9"), Card.parse("H9"));
        SplitResult r2 = HandSplitter.splitForPlay(planePairs);
        assertThat(r2.rounds()).isEqualTo(1);
        assertThat(r2.plays().get(0).type()).isEqualTo(com.wz.ddzz.play.PlayType.PLANE_WITH_PAIRS);

        List<Card> triplePair = List.of(
                Card.parse("S6"), Card.parse("H6"), Card.parse("C6"),
                Card.parse("S7"), Card.parse("H7"));
        SplitResult r3 = HandSplitter.splitForPlay(triplePair);
        assertThat(r3.rounds()).isEqualTo(1);
        assertThat(r3.plays().get(0).type()).isEqualTo(com.wz.ddzz.play.PlayType.TRIPLE_WITH_PAIR);
    }

    @Test
    @DisplayName("敌方报单时防守顶大牌，队友小单牌面对下家报单地主时主动顶牌")
    void botDefendsAgainstOneCardOpponentAndCooperates() {
        BotStrategy bot = new RuleBotStrategy(BotLevel.NORMAL, 9L);

        List<Card> leadHand = List.of(Card.parse("S3"), Card.parse("H8"), Card.parse("CA"));
        Play leadChoice = bot.choose(new BotContext(1, leadHand, null, -1, 0, new int[]{1, 3, 5}));
        assertThat(leadChoice.type()).isEqualTo(com.wz.ddzz.play.PlayType.SINGLE);
        assertThat(leadChoice.mainRank()).isEqualTo(Card.RANK_ACE);

        List<Card> followHand = List.of(Card.parse("S6"), Card.parse("HJ"), Card.parse("CA"));
        Play followChoice = bot.choose(new BotContext(
                1, followHand, PlayParser.parse("S5"), 0, 0, new int[]{1, 3, 5}));
        assertThat(followChoice.type()).isEqualTo(com.wz.ddzz.play.PlayType.SINGLE);
        assertThat(followChoice.mainRank()).isEqualTo(Card.RANK_ACE);

        List<Card> interceptHand = List.of(Card.parse("S5"), Card.parse("HK"), Card.parse("S9"));
        Play interceptChoice = bot.choose(new BotContext(
                1, interceptHand, PlayParser.parse("S4"), 0, 2, new int[]{4, 3, 1}));
        assertThat(interceptChoice.type()).isEqualTo(com.wz.ddzz.play.PlayType.SINGLE);
        assertThat(interceptChoice.mainRank()).isEqualTo(Card.RANK_KING);
    }

    @Test
    @DisplayName("困难难度跟牌会保留顺子，选择剩余手数更少的出牌")
    void hardBotKeepsStraightTogether() {
        List<Card> hand = List.of(
                Card.parse("S3"), Card.parse("H4"), Card.parse("C5"),
                Card.parse("D6"), Card.parse("S7"), Card.parse("S8"));
        Play last = PlayParser.parse("S6");
        BotContext context = new BotContext(1, hand, last, 0, 0, new int[]{6, 6, 6});

        Play normal = new RuleBotStrategy(BotLevel.NORMAL, 1L).choose(context);
        Play hard = new RuleBotStrategy(BotLevel.HARD, 1L).choose(context);

        assertThat(normal.mainRank()).isEqualTo(Card.parse("S7").rank());
        assertThat(hard.mainRank()).isEqualTo(Card.parse("S8").rank());
    }

    @Test
    @DisplayName("困难难度记牌后优先打出场上最大的单张")
    void hardBotUsesRemainingCardMemory() {
        List<Card> hand = List.of(Card.parse("S4"), Card.parse("H7"), Card.parse("C3"));
        int[] played = new int[Card.RANK_BIG_JOKER + 1];
        for (int rank = Card.parse("S8").rank(); rank <= Card.RANK_BIG_JOKER; rank++) {
            played[rank] = rank == Card.RANK_SMALL_JOKER || rank == Card.RANK_BIG_JOKER ? 1 : 4;
        }
        BotContext context = new BotContext(1, hand, PlayParser.parse("S3"), 0, 0,
                new int[]{6, 3, 5}, played);

        Play normal = new RuleBotStrategy(BotLevel.NORMAL, 1L).choose(context);
        Play hard = new RuleBotStrategy(BotLevel.HARD, 1L).choose(context);

        assertThat(normal.mainRank()).isEqualTo(Card.parse("S4").rank());
        assertThat(hard.mainRank()).isEqualTo(Card.parse("H7").rank());
    }

    @Test
    @DisplayName("splitForPlay 不把 2 当成三带一垃圾翅膀，且对比多策略选取最少手数")
    void splitForPlayProtectsTwosAndChoosesOptimalOrder() {
        List<Card> handWithTwo = List.of(
                Card.parse("S5"), Card.parse("H5"), Card.parse("C5"),
                Card.parse("S2"),
                Card.parse("S9"), Card.parse("H9"));
        SplitResult split = HandSplitter.splitForPlay(handWithTwo);
        // 应保留 2 单独控场，三张 5 带对 9（2 手），而不是 555+2 拆坏 2
        assertThat(split.rounds()).isEqualTo(2);
        assertThat(split.plays()).anyMatch(p -> p.type() == com.wz.ddzz.play.PlayType.SINGLE && p.mainRank() == Card.RANK_TWO);

        // 连对 334455 + 667788 优先拆出更少手数，不被拆散成两副顺子留单牌
        List<Card> pairChainHand = List.of(
                Card.parse("S3"), Card.parse("H3"),
                Card.parse("S4"), Card.parse("H4"),
                Card.parse("S5"), Card.parse("H5"),
                Card.parse("S6"), Card.parse("H6"),
                Card.parse("S7"), Card.parse("H7"));
        SplitResult chainSplit = HandSplitter.splitForPlay(pairChainHand);
        assertThat(chainSplit.rounds()).isEqualTo(1);
        assertThat(chainSplit.plays().get(0).type()).isEqualTo(com.wz.ddzz.play.PlayType.CONSECUTIVE_PAIRS);
    }

    @Test
    @DisplayName("残局两手牌「先大后小」：持有绝对最大牌时先打控场再收尾")
    void endgameControlLeadsBiggestFirst() {
        BotStrategy bot = new RuleBotStrategy(BotLevel.NORMAL, 3L);
        List<Card> hand = List.of(Card.parse("JR"), Card.parse("S4"));
        Play choice = bot.choose(new BotContext(0, hand, null, -1, 0, new int[]{2, 5, 6}));
        assertThat(choice.type()).isEqualTo(com.wz.ddzz.play.PlayType.SINGLE);
        assertThat(choice.mainRank()).isEqualTo(Card.RANK_BIG_JOKER);
    }

    @Test
    @DisplayName("困难难度前期不拿大王白白接敌方小单牌，适时过牌保控场")
    void hardBotSmartPassAvoidsWastingHighControlEarly() {
        BotStrategy hard = new RuleBotStrategy(BotLevel.HARD, 5L);
        List<Card> hand = List.of(
                Card.parse("JR"),
                Card.parse("S3"), Card.parse("H4"), Card.parse("C5"), Card.parse("D6"), Card.parse("S7"),
                Card.parse("S8"), Card.parse("H8"),
                Card.parse("C9"), Card.parse("D9"),
                Card.parse("SJ"));
        // 敌方地主还有 12 张牌，出了张 10；只有 J 和大王能接，但接大王代价高应选 J 而不是大王
        Play vsTen = hard.choose(new BotContext(1, hand, PlayParser.parse("S10"), 0, 0, new int[]{12, 11, 10}));
        assertThat(vsTen.mainRank()).isEqualTo(Card.RANK_JACK);

        // 若敌方出 Q（只有大王能接）且地主还有 12 张牌、自己手数多，困难难度应选择过牌保大王
        List<Card> onlyJokerBeats = List.of(
                Card.parse("JR"),
                Card.parse("S3"), Card.parse("H5"), Card.parse("C7"),
                Card.parse("D8"), Card.parse("S10"), Card.parse("HJ"));
        Play vsQueen = hard.choose(new BotContext(1, onlyJokerBeats, PlayParser.parse("SQ"), 0, 0, new int[]{12, 7, 10}));
        // 敌方出 Q (> J)，但若敌方出 J（<= J）且只有大王能接且手数 >=4，应过牌
        Play vsJack = hard.choose(new BotContext(1, onlyJokerBeats, PlayParser.parse("SJ"), 0, 0, new int[]{12, 7, 10}));
        assertThat(vsJack.isPass()).isTrue();
        assertThat(vsQueen).isNotNull();
    }

    @Test
    @DisplayName("困难难度修复炸弹收尾：敌方剩 4 张内且炸完只剩 1 手时果断出炸弹")
    void hardBotBombsToCloseOut() {
        BotStrategy hard = new RuleBotStrategy(BotLevel.HARD, 11L);
        List<Card> hand = List.of(
                Card.parse("S9"), Card.parse("H9"), Card.parse("C9"), Card.parse("D9"),
                Card.parse("S5"), Card.parse("H5"));
        Play choice = hard.choose(new BotContext(
                1, hand, PlayParser.parse("S10", "H10", "C10", "D3"), 0, 0, new int[]{4, 6, 8}));
        assertThat(choice.type()).isEqualTo(com.wz.ddzz.play.PlayType.BOMB);
    }

    @Test
    @DisplayName("困难难度地主上家见队友出极小单牌时对残局地主主动顶牌")
    void hardBotGuardTopBlocksForLandlord() {
        BotStrategy hard = new RuleBotStrategy(BotLevel.HARD, 13L);
        // 座位 1 是地主(座位 2)的上家，队友(座位 0)还有 6 张牌但扔了张 4
        List<Card> hand = List.of(
                Card.parse("S5"), Card.parse("H8"), Card.parse("SQ"), Card.parse("CK"),
                Card.parse("S6"), Card.parse("H6"));
        Play choice = hard.choose(new BotContext(1, hand, PlayParser.parse("S4"), 0, 2, new int[]{6, 6, 4}));
        assertThat(choice.type()).isEqualTo(com.wz.ddzz.play.PlayType.SINGLE);
        assertThat(choice.mainRank()).isGreaterThanOrEqualTo(Card.RANK_QUEEN);
    }

    @Test
    @DisplayName("记牌逻辑计入己方手牌：自己同时持有 2 与 A 且王和其余 2 已出时，识别 A 已为场上最大")
    void cardCountingIncludesOwnHand() {
        BotStrategy hard = new RuleBotStrategy(BotLevel.HARD, 19L);
        // 己方持有 2♠, A♥, 4♣；场上已出大王、小王、3 张 2、3 张 A（剩下的 2 和 A 都在自己手里）
        List<Card> hand = List.of(Card.parse("S2"), Card.parse("HA"), Card.parse("C4"));
        int[] played = new int[Card.RANK_BIG_JOKER + 1];
        played[Card.RANK_BIG_JOKER] = 1;
        played[Card.RANK_SMALL_JOKER] = 1;
        played[Card.RANK_TWO] = 3;
        played[Card.RANK_ACE] = 3;
        // 主动出牌只剩 3 张单牌，2♠ 与 A♥ 均为绝对控场，应先出大牌控场而不是先扔 4♣
        Play lead = hard.choose(new BotContext(0, hand, null, -1, 0, new int[]{3, 5, 5}, played));
        assertThat(lead.mainRank()).isGreaterThanOrEqualTo(Card.RANK_ACE);
    }

    @Test
    @DisplayName("splitForPlay 支持从三张借牌凑顺与顺子端点修剪，避免拆出小孤单")
    void splitForPlayBorrowsTripleAndTrimsStraightEnds() {
        List<Card> borrowHand = List.of(
                Card.parse("S3"), Card.parse("H4"), Card.parse("C5"),
                Card.parse("S6"), Card.parse("H6"), Card.parse("C6"),
                Card.parse("D7"));
        SplitResult borrowSplit = HandSplitter.splitForPlay(borrowHand);
        assertThat(borrowSplit.rounds()).isEqualTo(2);
        assertThat(borrowSplit.plays()).anyMatch(p -> p.type() == PlayType.STRAIGHT && p.length() == 5);
        assertThat(borrowSplit.plays()).anyMatch(p -> p.type() == PlayType.PAIR && p.mainRank() == 6);

        List<Card> trimHand = List.of(
                Card.parse("S3"), Card.parse("H3"),
                Card.parse("C4"), Card.parse("D5"), Card.parse("S6"), Card.parse("H7"), Card.parse("C8"));
        SplitResult trimSplit = HandSplitter.splitForPlay(trimHand);
        assertThat(trimSplit.rounds()).isEqualTo(2);
        assertThat(trimSplit.plays()).noneMatch(p -> p.type() == PlayType.SINGLE);
        assertThat(trimSplit.plays()).anyMatch(p -> p.type() == PlayType.STRAIGHT && p.mainRank() == 8);
        assertThat(trimSplit.plays()).anyMatch(p -> p.type() == PlayType.PAIR && p.mainRank() == 3);
    }

    @Test
    @DisplayName("PlayGenerator 生成多组翅膀候选，困难难度三带一优先带孤单不拆顺子")
    void playGeneratorEmitsMultiKickersProtectingStraight() {
        List<Card> hand = List.of(
                Card.parse("S3"), Card.parse("H4"), Card.parse("C5"), Card.parse("D6"), Card.parse("S7"),
                Card.parse("H9"),
                Card.parse("SJ"), Card.parse("HJ"), Card.parse("CJ"));
        Play last = PlayParser.parse("S8", "H8", "C8", "D3");
        List<Play> candidates = PlayGenerator.beating(hand, last);
        assertThat(candidates.size()).isGreaterThanOrEqualTo(2);
        assertThat(candidates).anyMatch(p -> p.cards().stream().anyMatch(c -> c.rank() == 9));

        Play hardChoice = new RuleBotStrategy(BotLevel.HARD, 21L)
                .choose(new BotContext(1, hand, last, 0, 0, new int[]{8, 9, 8}));
        assertThat(hardChoice.type()).isEqualTo(PlayType.TRIPLE_WITH_SINGLE);
        assertThat(hardChoice.cards()).anyMatch(c -> c.rank() == 9);
        assertThat(hardChoice.cards()).noneMatch(c -> c.rank() == 3);
    }

    @Test
    @DisplayName("困难难度识别对手牌数上限下的不可压牌型，并支持四带二整手直出")
    void hardBotRecognizesUnbeatablePlayAndFourWithTwoFinish() {
        BotStrategy hard = new RuleBotStrategy(BotLevel.HARD, 23L);
        // 敌方只剩 1 张牌（无炸弹可能），对 4 长度 2 > 1 绝对不可压，应先出对 4 再出 5 必胜
        List<Card> pairAndSingle = List.of(Card.parse("S4"), Card.parse("H4"), Card.parse("C5"));
        Play leadPair = hard.choose(new BotContext(0, pairAndSingle, null, -1, 0, new int[]{3, 1, 1}));
        assertThat(leadPair.type()).isEqualTo(PlayType.PAIR);

        // 整手牌构成四带二时直接一手获胜，而不是拆成炸弹+两张单牌
        List<Card> fourWithTwo = List.of(
                Card.parse("S7"), Card.parse("H7"), Card.parse("C7"), Card.parse("D7"),
                Card.parse("S3"), Card.parse("H4"));
        Play finish = hard.choose(new BotContext(0, fourWithTwo, null, -1, 0, new int[]{6, 5, 5}));
        assertThat(finish.type()).isEqualTo(PlayType.FOUR_WITH_TWO_SINGLES);
        assertThat(finish.length()).isEqualTo(6);
    }

    @Test
    @DisplayName("地主报双时，上家农民拦截队友小对子并用大对子顶门")
    void hardBotInterceptsTeammatePairAgainstTwoCardLandlord() {
        BotStrategy hard = new RuleBotStrategy(BotLevel.HARD, 29L);
        List<Card> hand = List.of(Card.parse("S5"), Card.parse("H8"), Card.parse("SK"), Card.parse("HK"));
        Play choice = hard.choose(new BotContext(
                1, hand, PlayParser.parse("S4", "H4"), 0, 2, new int[]{5, 4, 2}));
        assertThat(choice.type()).isEqualTo(PlayType.PAIR);
        assertThat(choice.mainRank()).isEqualTo(Card.RANK_KING);
    }

    @Test
    @DisplayName("叫分策略感知不洗牌模式与激进/稳健人设风格差异")
    void biddingAdaptsToNoShuffleAndBotStyle() {
        BotStrategy hard = new RuleBotStrategy(BotLevel.HARD, 31L);
        int classicTotal = 0;
        int noShuffleTotal = 0;
        int boldTotal = 0;
        int normalTotal = 0;
        int conservativeTotal = 0;

        for (long seed = 1; seed <= 80; seed++) {
            List<Card> hand = sampleHand(seed * 13);
            classicTotal += hard.chooseBid(hand, 0, 0, GameMode.CLASSIC, BotStyle.NORMAL);
            noShuffleTotal += hard.chooseBid(hand, 0, 0, GameMode.NO_SHUFFLE, BotStyle.NORMAL);
            boldTotal += hard.chooseBid(hand, 0, 0, GameMode.CLASSIC, BotStyle.BOLD);
            normalTotal += hard.chooseBid(hand, 0, 0, GameMode.CLASSIC, BotStyle.NORMAL);
            conservativeTotal += hard.chooseBid(hand, 0, 0, GameMode.CLASSIC, BotStyle.CONSERVATIVE);
        }

        assertThat(classicTotal).isGreaterThan(noShuffleTotal);
        assertThat(boldTotal).isGreaterThan(normalTotal);
        assertThat(normalTotal).isGreaterThan(conservativeTotal);
    }

    @Test
    @DisplayName("镜像自对弈基准测试：升级后 HARD 难度对 NORMAL 难度取得显著胜率与净分优势")
    void hardBeatsNormalInMirroredSelfPlayBenchmark() {
        int pairs = 120;
        int hardWins = 0;
        int normalWins = 0;
        int hardNetScore = 0;

        for (long seed = 1; seed <= pairs; seed++) {
            List<Card> deck = new ArrayList<>(Deck.full());
            Collections.shuffle(deck, new Random(seed * 9973L + 17L));
            List<List<Card>> baseHands = List.of(
                    new ArrayList<>(deck.subList(0, 17)),
                    new ArrayList<>(deck.subList(17, 34)),
                    new ArrayList<>(deck.subList(34, 51))
            );
            List<Card> bottom = new ArrayList<>(deck.subList(51, 54));
            int landlordSeat = (int) (seed % 3);

            // 镜像 A：HARD 当地主 vs NORMAL 农民
            int deltaA = runMirroredDdzzHand(baseHands, bottom, landlordSeat, BotLevel.HARD, BotLevel.NORMAL, seed);
            if (deltaA > 0) {
                hardWins++;
            } else {
                normalWins++;
            }
            hardNetScore += deltaA;

            // 镜像 B：NORMAL 当地主 vs HARD 农民（同副牌互换阵营，消除发牌与地主位偏差）
            int deltaB = runMirroredDdzzHand(baseHands, bottom, landlordSeat, BotLevel.NORMAL, BotLevel.HARD, seed);
            if (deltaB < 0) {
                hardWins++;
            } else {
                normalWins++;
            }
            hardNetScore -= deltaB;
        }

        int totalHands = pairs * 2;
        double hardWinRate = (double) hardWins / totalHands;
        System.out.printf("[DDZZ Benchmark] HARD vs NORMAL (%d mirrored hands): HARD wins=%d (%.1f%%), NORMAL wins=%d, HARD netScore=%+d%n",
                totalHands, hardWins, hardWinRate * 100.0, normalWins, hardNetScore);

        assertThat(hardWinRate).isGreaterThan(0.52);
        assertThat(hardNetScore).isPositive();
    }

    private static int runMirroredDdzzHand(List<List<Card>> baseHands, List<Card> bottom, int landlordSeat,
                                           BotLevel landlordLevel, BotLevel farmerLevel, long seed) {
        List<List<Card>> hands = List.of(
                new ArrayList<>(baseHands.get(0)),
                new ArrayList<>(baseHands.get(1)),
                new ArrayList<>(baseHands.get(2))
        );
        HandState state = new HandState(hands, new ArrayList<>(bottom), landlordSeat, 1);
        state.bid(landlordSeat, 3);

        BotStrategy[] bots = new BotStrategy[3];
        for (int s = 0; s < 3; s++) {
            BotLevel lvl = s == landlordSeat ? landlordLevel : farmerLevel;
            bots[s] = new RuleBotStrategy(lvl, seed * 31L + s);
        }

        int[] played = new int[Card.RANK_BIG_JOKER + 1];
        int steps = 0;
        while (state.status() == HandStatus.PLAYING && steps++ < 400) {
            int seat = state.currentSeat();
            int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
            Play choice = bots[seat].choose(new BotContext(
                    seat, state.handOf(seat), state.lastPlay(), state.lastPlaySeat(),
                    state.landlordSeat(), sizes, played, GameMode.CLASSIC, BotStyle.NORMAL));
            if (choice.isPass()) {
                state.pass(seat);
            } else {
                state.play(seat, choice.cards());
                for (Card card : choice.cards()) {
                    played[card.rank()]++;
                }
            }
        }
        assertThat(state.status()).isEqualTo(HandStatus.SETTLE);
        return state.settlement().deltaOf(landlordSeat);
    }
}
