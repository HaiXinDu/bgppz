package com.wz.admin.repo;

import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.deal.policy.DealPolicy;
import com.wz.score.game.GameCodes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PolicyRepositoryConflictTest {

    private JdbcTemplate jdbcTemplate;
    private PolicyRepository repository;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        repository = new PolicyRepository(jdbcTemplate, new SnowflakeIdGenerator(1, 1));
    }

    @Test
    void allowsConcurrentClassicAndNoShuffleNewbiePolicies() {
        DealPolicy activeClassic = newbiePolicy(1L, DealPolicy.MODE_CLASSIC);
        when(jdbcTemplate.query(anyString(), ArgumentMatchers.<RowMapper<DealPolicy>>any()))
                .thenReturn(List.of(activeClassic));

        DealPolicy candidateNoShuffle = newbiePolicy(2L, DealPolicy.MODE_NO_SHUFFLE);
        assertTrue(repository.findConflict(candidateNoShuffle).isEmpty());

        DealPolicy candidateClassic = newbiePolicy(3L, DealPolicy.MODE_CLASSIC);
        Optional<DealPolicy> sameModeConflict = repository.findConflict(candidateClassic);
        assertTrue(sameModeConflict.isPresent());
        assertEquals(1L, sameModeConflict.get().id());

        // Self-update of the same policy id does not conflict with itself
        assertTrue(repository.findConflict(newbiePolicy(1L, DealPolicy.MODE_CLASSIC)).isEmpty());
    }

    @Test
    void rejectsAllModeOverlappingWithClassicOrNoShuffle() {
        DealPolicy activeClassic = newbiePolicy(1L, DealPolicy.MODE_CLASSIC);
        DealPolicy activeNoShuffle = newbiePolicy(2L, DealPolicy.MODE_NO_SHUFFLE);
        when(jdbcTemplate.query(anyString(), ArgumentMatchers.<RowMapper<DealPolicy>>any()))
                .thenReturn(List.of(activeClassic, activeNoShuffle));

        DealPolicy candidateAll = newbiePolicy(3L, DealPolicy.MODE_ALL);
        Optional<DealPolicy> conflictWithAll = repository.findConflict(candidateAll);
        assertTrue(conflictWithAll.isPresent());
        assertEquals(1L, conflictWithAll.get().id());
    }

    @Test
    void rejectsSpecificModeWhenExistingPolicyUsesAllMode() {
        DealPolicy activeAll = newbiePolicy(10L, DealPolicy.MODE_ALL);
        when(jdbcTemplate.query(anyString(), ArgumentMatchers.<RowMapper<DealPolicy>>any()))
                .thenReturn(List.of(activeAll));

        assertEquals(10L, repository.findConflict(newbiePolicy(11L, DealPolicy.MODE_CLASSIC))
                .orElseThrow().id());
        assertEquals(10L, repository.findConflict(newbiePolicy(12L, DealPolicy.MODE_NO_SHUFFLE))
                .orElseThrow().id());
    }

    private static DealPolicy newbiePolicy(long id, String gameMode) {
        return new DealPolicy(
                id, "policy-" + id, GameCodes.DDZZ, gameMode,
                "NEWBIE", "10", 0.55, 0.65, 1.0,
                4, 10, 5, 100, 10, true);
    }
}
