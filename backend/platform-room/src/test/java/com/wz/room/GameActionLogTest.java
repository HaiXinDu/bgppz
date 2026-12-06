package com.wz.room;

import com.wz.deal.DealPipeline;
import com.wz.deal.policy.KillSwitch;
import com.wz.ddzz.play.Play;
import com.wz.room.repo.GameRepository;
import com.wz.room.service.DealPolicyProvider;
import com.wz.room.service.TableBroadcaster;
import com.wz.room.service.TableRegistry;
import com.wz.room.service.TableService;
import com.wz.ai.winrate.WinRateTable;
import com.wz.room.model.Table;
import com.wz.room.snapshot.TableSnapshot;
import com.wz.room.snapshot.TableSnapshotStore;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GameActionLogTest {

    private final RecordingRepository repository = new RecordingRepository();
    private final TableRegistry registry = new TableRegistry();
    private final RecordingService service = new RecordingService(registry, repository);

    @Test
    @DisplayName("叫分、出牌、不出都会按序落库")
    void recordsBidPlayAndPass() {
        Table table = startTable();
        service.bid(table.id(), 0, table.seat(0).userId(), 3);
        String card = table.hand().state().handOf(0).get(0).code();
        service.play(table.id(), 0, table.seat(0).userId(), List.of(card));
        service.pass(table.id(), 1, table.seat(1).userId());

        assertThat(repository.actions).hasSize(3);
        assertThat(repository.actions.get(0).type()).isEqualTo("BID");
        assertThat(repository.actions.get(0).seq()).isEqualTo(1);
        assertThat(repository.actions.get(0).score()).isEqualTo(3);
        assertThat(repository.actions.get(0).source()).isEqualTo("HUMAN");
        assertThat(repository.actions.get(1).type()).isNotIn("BID", "PASS");
        assertThat(repository.actions.get(1).seq()).isEqualTo(2);
        assertThat(repository.actions.get(2).type()).isEqualTo("PASS");
        assertThat(repository.actions.get(2).seq()).isEqualTo(3);
        assertThat(repository.actions.get(2).isPass()).isTrue();
    }

    @Test
    @DisplayName("快照重放后继续落库，序号接上历史动作")
    void restoresActionSequence() {
        Table table = startTable();
        service.bid(table.id(), 0, table.seat(0).userId(), 3);
        String card = table.hand().state().handOf(0).get(0).code();
        service.play(table.id(), 0, table.seat(0).userId(), List.of(card));

        TableSnapshot snapshot = TableSnapshot.of(table);
        RecordingService fresh = new RecordingService(new TableRegistry(), repository);
        fresh.restore(snapshot);

        int seatNo = fresh.view(table.id()).currentSeat();
        long userId = fresh.tables().get(0).seat(seatNo).userId();
        fresh.pass(table.id(), seatNo, userId);

        assertThat(repository.actions).hasSize(3);
        assertThat(repository.actions.get(repository.actions.size() - 1).seq()).isEqualTo(3);
        assertThat(repository.actions.get(repository.actions.size() - 1).type()).isEqualTo("PASS");
    }

    private Table startTable() {
        Table table = service.createTable(1);
        for (int seat = 0; seat < 3; seat++) {
            service.join(table.id(), 1000L + seat, "P" + seat, "sess-" + seat);
        }
        for (int seat = 0; seat < 3; seat++) {
            service.ready(table.id(), seat, table.seat(seat).userId(), true);
        }
        return table;
    }

    private static final class RecordingService extends TableService {

        private RecordingService(TableRegistry registry, GameRepository repository) {
            super(registry, new DealPipeline(WinRateTable.empty()), DealPolicyProvider.empty(),
                    KillSwitch.alwaysOn(), repository, TableBroadcaster.noop(),
                    com.wz.score.ScoreBoard.noop(), TableSnapshotStore.noop(),
                    com.wz.room.cluster.TableLock.none(), new com.wz.room.config.RoomSettings());
        }
    }

    private record SavedAction(String type, int seq, int seat, int score, boolean isPass,
                               String source, List<String> cards) {
    }

    private static final class RecordingRepository implements GameRepository {

        private final List<SavedAction> actions = new ArrayList<>();

        @Override
        public long saveHand(long tableId, int roundNo, int baseScore, com.wz.deal.DealResult deal,
                             Long policyId, long[] userIds) {
            return 900_000L;
        }

        @Override
        public void saveBid(long handId, int seq, int seat, int score, String source) {
            actions.add(new SavedAction("BID", seq, seat, score, false, source, List.of()));
        }

        @Override
        public void savePlay(long handId, int seq, int seat, Play play, String source) {
            actions.add(new SavedAction(play.type().name(), seq, seat, 0, play.isPass(), source,
                    play.cards().stream().map(com.wz.ddzz.card.Card::code).toList()));
        }

        @Override
        public void settleHand(long handId, int landlordSeat, int winnerSeat, int multiplier, int[] deltas) {
        }

        @Override
        public void addUserScore(long userId, int delta) {
        }
    }
}
